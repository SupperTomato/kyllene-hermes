#!/usr/bin/env bash
# Builds Luna's built-in tailnet node (tailnode.go) as an Android library with gomobile:
#   tailnet/build-aar.sh <output .aar> [report dir]
# Needs Go (go.mod's version is fetched by the go command itself), the Android SDK and an NDK. Gradle runs it for
# -Pluna.tailnet=true (tailnet/tailnet.gradle.kts); the fork's APK and test workflows pass that property.
# The report dir, when given, gets go.mod, go.sum and the library's size, for checking a build made elsewhere.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="$(realpath -m "$1")"
report="${2:-}"
cd "$here"

ndk="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}"
if [ -z "$ndk" ] || [ ! -d "$ndk" ]; then
  sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  ndk="$(ls -d "$sdk"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
fi
if [ -z "$ndk" ] || [ ! -d "$ndk" ]; then
  echo "tailnet: no Android NDK found (set ANDROID_NDK_HOME)" >&2
  exit 1
fi
export ANDROID_NDK_HOME="$ndk"
export GOTOOLCHAIN="${GOTOOLCHAIN:-auto}"
export GOFLAGS="${GOFLAGS:-} -mod=mod"
echo "tailnet: NDK $ndk, $(go version)"

# gomobile and gobind at the x/mobile version go.sum pins (the newest when it pins none yet).
go get golang.org/x/mobile/bind
go mod tidy
mobile="$(go list -m -f '{{.Version}}' golang.org/x/mobile)"
gobin="$(go env GOPATH)/bin"
go install "golang.org/x/mobile/cmd/gomobile@$mobile" "golang.org/x/mobile/cmd/gobind@$mobile"
export PATH="$gobin:$PATH"
gomobile init

mkdir -p "$(dirname "$out")"
# 64-bit ARM only: phones are arm64, and each more ABI adds ~20 MB to the APK.
gomobile bind -target=android/arm64 -androidapi 26 -javapkg dev.hermeskotlin.tailnet -trimpath -ldflags='-s -w' \
  -o "$out" .
ls -l "$out"

if [ -n "$report" ]; then
  mkdir -p "$report"
  cp go.mod go.sum "$report/"
  { echo "aar_bytes=$(stat -c %s "$out")"; echo "go=$(go version)"; echo "x_mobile=$mobile"; } > "$report/build.txt"
  python3 - "$out" >> "$report/build.txt" <<'EOF'
import io, sys, zipfile
aar = zipfile.ZipFile(sys.argv[1])
for i in aar.infolist():
    print(f"{i.filename} {i.file_size}")
for name in zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))).namelist():
    print("class", name)
EOF
fi
