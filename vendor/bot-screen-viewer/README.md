# The bot's screen viewer page

The page Luna loads to show a bot's screen (the gateway's Bot Desktop): [noVNC](https://novnc.com/), the RFB
client, plus the glue in `src/entry.js`, bundled into one file, `dist/bot-screen-viewer.html` (about 190 KB).
Adapted from Giton22/kyllene PR #319 (MIT); not to be confused with the in-chat agent screens (A2UI).

## Why it is built here and committed

noVNC is published as ES modules, and a browser won't load a module script from a `file://` address, which is
where the app serves the page from (below). So the modules are bundled into one classic script and the result is
committed: the app's build needs neither Node nor a network. Run `./build.sh` after upgrading noVNC and commit what
it writes. It fetches the pinned release from npm, patches it, bundles the page and copies the licences of what it
carries into `dist/`.

## The patches

Both are applied while building, and both stop the build if noVNC's files change shape.

- `core/util/browser.js` ends with a top-level `await`, which a classic script can't have. It guards the H.264
  encoding, which the gateway's screen doesn't offer, so the check becomes `false`.
- `patches/novnc-viewport-zoom.patch` adds a zoom of the view. noVNC can only scale the screen to fit, and its own
  pinch sends Ctrl and the mouse wheel, which zooms the program on the other end. The patch gives the display a
  `zoom` (the part of the screen that is looked at, its middle staying put) and the connection a `dragView`. The
  zoom is not a CSS transform, so the pixel under the user's finger stays the pixel the bot's screen has.

## The gestures

- tap: a click on the bot's screen; two taps: a double click.
- pinch: the zoom of the view, taken from noVNC before it reaches the canvas, so no Ctrl+wheel reaches the bot.
- drag: the bot's mouse while the whole screen shows, the view itself once zoomed in.
- two fingers: the bot's scroll; long press: its right click.

## Why the page is served from a file

The gateway refuses a display stream to a page on another web origin before the upgrade is accepted, and trusts
a page without one (`hermes_cli/web_server_boundary.py`: `file://`, `null` and app schemes are non-web origins).
So the page is served from a `file://` address: on Android from the app's assets, on the desktop from a temporary
file. A `file://` document is also a secure context, which noVNC needs.

## The contract

Neither side hands the other a credential:

- app to page: `window.lunaBotScreen.setViewOnly(bool)`, `.sendKey(keysym, down)`, `.paste(text)` (puts the text
  on the bot's clipboard, then presses Ctrl+V there), `.focus()`, `.disconnect()`, `.setZoom(factor)`. Keys and
  paste do nothing while the page is view-only; the gateway drops a watcher's input anyway.
- page to app: a navigation to `luna-screen://bot?state=...`, which the app intercepts and blocks. The states are
  `connected`, `failed` (with a `reason` code), `closed` and `zoom` (with `zoom=<factor>`).

The page's parameters, in the fragment: `ws`, the display stream's address with the gateway's single-use ticket
in it, and `viewOnly`.

The page draws no background of its own (the body and noVNC's screen are transparent): the app draws the theme's
surface behind it, so the room around a screen of another shape is the app's colour, not a black of the page's.

## Licence

noVNC is MPL-2.0 and the bundled page is covered by it; noVNC's core carries pako, which is MIT. Both licences and
noVNC's authors travel with the page in `dist/` (`LICENSE.noVNC.txt`, `AUTHORS.noVNC.txt`, `LICENSE.pako.txt`),
which is what the apps package: the Android app as assets, the desktop app as resources. `shared/ui`'s
`verifyBotScreenViewerNotices` task stops a build that would package the page without them.
