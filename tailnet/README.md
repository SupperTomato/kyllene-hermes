# Luna's built-in tailnet node

`tailnode.go` is a small Go library around [tsnet](https://pkg.go.dev/tailscale.com/tsnet) (BSD-3-Clause), built with
gomobile into an Android library for the `full` flavour. It lets Luna join the user's tailnet as a device of its own,
so a gateway on the tailnet is reached without the tailnet app and without Android's one VPN slot. Written for Luna
(no code from other clients).

- Only Luna's own connections to tailnet hosts (`*.ts.net`, 100.64.0.0/10, fd7a:115c:a1e0::/48) go through it:
  Kotlin asks `Forward("host:port")` for a loopback port, binds its socket, announces the source port with `Admit`
  and connects; other connections to that port are dropped. Everything else goes direct.
- Its state (keys, login) is one AES-256-GCM sealed file under the app's no-backup folder; the key lives in Luna's
  encrypted store. No logs are uploaded.
- `NetworkChanged` (Android network changes) and `Unstick` (a dial that stalls: rebind and look for a new path).

Build: `tailnet/build-aar.sh <out.aar> [report dir]` (Go per `go.mod`, the Android SDK and an NDK). Gradle builds it for
`-Pluna.tailnet=true` (`tailnet.gradle.kts`, applied from `androidApp/build.gradle.kts`); the fork's `fork-apk.yml`
and `fork-tests.yml` (apps part) pass it. Without the property the app is built exactly as before and the feature
stays hidden (`TailnetNodeAndroid` finds no library). arm64-v8a only (about 8 MB more in the APK).
