#!/usr/bin/env bash
# Rebuilds the page Luna loads to show a bot's screen (adapted from Giton22/kyllene PR #319, MIT).
#
# The page is noVNC (the RFB client) plus the glue in src/entry.js, bundled into one file: the app serves it
# from a file:// address, and a browser won't load a module script from there.
#
# The result is committed (dist/bot-screen-viewer.html), so the app's build needs neither Node nor a network.
# Run this when noVNC is upgraded, and commit what it writes.
#
# Usage: ./build.sh
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
VERSION="1.7.0"   # The noVNC release the page is built from.
ESBUILD="0.25.0" # The bundler.

WORK="$(mktemp -d)"
echo "Working in $WORK"

echo "Fetching noVNC $VERSION"
cd "$WORK"
npm pack "@novnc/novnc@$VERSION" >/dev/null
tar -xzf "novnc-novnc-$VERSION.tgz"

# noVNC's licence travels with the code it covers, and so does pako's (noVNC's core carries it). dist/ is what the
# apps package, so the notices go there.
mkdir -p "$HERE/dist"
cp package/LICENSE.txt "$HERE/dist/LICENSE.noVNC.txt"
cp package/AUTHORS "$HERE/dist/AUTHORS.noVNC.txt"
cp package/vendor/pako/LICENSE "$HERE/dist/LICENSE.pako.txt"

echo "Installing esbuild $ESBUILD"
# A package of its own, so npm installs here and not into a project further up.
echo '{"private":true}' > package.json
npm install --no-audit --no-fund --silent "esbuild@$ESBUILD" >/dev/null

# The glue imports noVNC's core by a relative path, and the core imports the pako it ships with.
mkdir -p novnc
cp -R package/core novnc/core
cp -R package/vendor novnc/vendor
cp "$HERE/src/entry.js" novnc/entry.js

# Luna's patch: a zoom of the view, which noVNC has no public way of asking for. It must apply to this exact
# release, so the build stops when it doesn't.
echo "Applying Luna's patch to noVNC"
(cd novnc && git apply -p1 --verbose "$HERE/patches/novnc-viewport-zoom.patch")

echo "Patching noVNC's browser checks"
node - <<'NODE'
const fs = require('fs');
const path = require('path');
const file = path.join(process.cwd(), 'novnc', 'core', 'util', 'browser.js');
const before = fs.readFileSync(file, 'utf8');
const needle = 'supportsWebCodecsH264Decode = await _checkWebCodecsH264DecodeSupport();';
if (!before.includes(needle)) {
    throw new Error("noVNC's browser checks changed: the patch below no longer applies.");
}
// The check needs a top-level await, which a classic script can't have. It guards the H.264 encoding, which the
// gateway's screen doesn't offer.
const after = before.replace(needle,
    "// Luna's patch: no top-level await in a classic script, and the gateway's screen\n" +
    "// offers no H.264 encoding for this to guard.\n" +
    "supportsWebCodecsH264Decode = false;");
fs.writeFileSync(file, after);
NODE

echo "Bundling"
./node_modules/.bin/esbuild novnc/entry.js \
    --bundle --format=iife --target=es2022 --minify --legal-comments=none \
    --outfile=bundle.js

echo "Writing the page"
node - "$HERE" "$VERSION" <<'NODE'
const fs = require('fs');
const path = require('path');
const here = process.argv[2];
const version = process.argv[3];
const bundle = fs.readFileSync(path.join(process.cwd(), 'bundle.js'), 'utf8');
const page = `<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<title>Bot's screen</title>
<!--
  This page is Luna's, and it carries two other projects' code:

    noVNC ${version} (Mozilla Public License 2.0) https://github.com/novnc/noVNC
    pako 1.0.3 (MIT License) https://github.com/nodeca/pako

  Their licence texts and authors travel with this page: LICENSE.noVNC.txt, AUTHORS.noVNC.txt and
  LICENSE.pako.txt, in the same place as this file. The glue is adapted from Giton22/kyllene PR #319 (MIT).
-->
<style>
  /* Transparent: the app draws the theme's surface behind the page, so any room around the picture is the app's. */
  html, body { margin: 0; padding: 0; height: 100%; background: transparent; overflow: hidden; }
  /* The page is the screen: the browser may neither scroll nor zoom it. The viewer has a zoom of its own. */
  #screen { width: 100%; height: 100%; overflow: hidden; touch-action: none; overscroll-behavior: none; }
</style>
</head>
<body>
<!-- noVNC mounts its own canvas inside this element, so it is a container: a canvas in a canvas never paints. -->
<div id="screen"></div>
<script>
// If the viewer below never starts, say so: a browser too old to parse it would leave the app waiting.
window.setTimeout(function () {
  if (!window.lunaBotScreen) {
    window.location.href = 'luna-screen://bot?state=failed&reason=too-old';
  }
}, 8000);
</script>
<script>${bundle}</script>
</body>
</html>
`;
fs.mkdirSync(path.join(here, 'dist'), { recursive: true });
fs.writeFileSync(path.join(here, 'dist', 'bot-screen-viewer.html'), page);
NODE

echo "Wrote $HERE/dist/bot-screen-viewer.html"
