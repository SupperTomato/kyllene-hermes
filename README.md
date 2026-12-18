Luna's source: https://github.com/SupperTomato/luna

<div align="center">

<img src="docs/logo.svg" alt="Luna's crescent mark" width="104" height="104">

# Luna

**Your own Hermes Agent, by moonlight: on your phone, your wrist and your desktop.**

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-F2CE86?style=flat&logo=android&logoColor=white&labelColor=0D1324)](#getting-started)
[![Wear OS](https://img.shields.io/badge/Wear%20OS-companion-F2CE86?style=flat&logo=wearos&logoColor=white&labelColor=0D1324)](#features)
[![Pebble](https://img.shields.io/badge/Pebble-watchapp-F2CE86?style=flat&labelColor=0D1324)](pebbleApp/README.md)
[![Desktop](https://img.shields.io/badge/Desktop-Linux%20%C2%B7%20Windows%20%C2%B7%20macOS-F2CE86?style=flat&labelColor=0D1324)](#the-desktop-app)
[![Kotlin Multiplatform](https://img.shields.io/badge/Kotlin-Multiplatform-9DB4FF?style=flat&logo=kotlin&logoColor=white&labelColor=0D1324)](#development)
[![License: MIT](https://img.shields.io/badge/license-MIT-82DCC6?style=flat&labelColor=0D1324)](LICENSE)
[![Based on Kyllene](https://img.shields.io/badge/based%20on-Kyllene-C6A8FF?style=flat&labelColor=0D1324)](https://github.com/Giton22/kyllene)

<img src="docs/images/hero.png" alt="Luna's home screen in Night and in Dawn, side by side under a dusk sky" width="100%">

</div>

Luna is a free, open-source client for [Hermes Agent](https://github.com/NousResearch/hermes-agent) on **Android**,
**Wear OS**, **Pebble** and the **desktop**. Chat with your own Hermes agent, talk to it, approve what it wants to do
and follow its work, wherever you are.

It connects to the `hermes dashboard` you already run on a server, homelab, VPS or Tailnet, the same way Hermes
Desktop's "Remote gateway" connection does. There is no Luna server and no account: the app talks to your gateway
directly.

Luna is a redesigned fork of [Kyllene](https://github.com/Giton22/kyllene) by Giton22. It keeps everything Kyllene does and gives it a new face,
**Moonlight**:

- **Night and Dawn.** A deep navy sky with a soft gold moonglow and faint stars, or warm paper with a peach glow.
  Glass cards, one gold accent, and round tinted icons. It follows your system's light or dark mode.
- **The moon is Hermes.** One moon orb stands for the assistant everywhere: lit like tonight's real moon when idle,
  circled by a thin gold arc while it works, full and rippling while it listens.
- **A floating dock** with Talk in the middle: a gold button that starts a voice chat from anywhere.
- **Today, Inbox and the Magpie pages**, new homes for your brief, what needs you and how your gateway is doing.

> [!NOTE]
> Luna is an independent project. It isn't made or endorsed by Nous Research, and it isn't the original Kyllene app.
> Luna has no published releases, store listings, Flatpak repository or website, and its repository has issues
> turned off: you build it from source.

## Contents

- [Screenshots](#screenshots)
- [Features](#features)
- [Getting started](#getting-started)
- [Privacy](#privacy)
- [Development](#development)
- [Credits](#credits)
- [License](#license)

## Screenshots

Every screen comes in Night and Dawn. All of them show sample data, not a real gateway.

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/images/home.png" alt="Home in Night and Dawn: the greeting, pinned chats and the floating dock"><br><b>Home</b>: pinned chats, recent chats and the dock</td>
    <td align="center" width="50%"><img src="docs/images/chat.png" alt="A chat in Night and Dawn: a reply with Markdown and the composer"><br><b>Chat</b>: streaming replies, Markdown and tools</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/talk.png" alt="Talk in Night and Dawn: the full moon listening, with live captions"><br><b>Talk</b>: hands-free voice chat with the moon</td>
    <td align="center"><img src="docs/images/today.png" alt="Today in Night and Dawn: the daily brief, tonight's moon and what's coming up"><br><b>Today</b>: the daily brief and what's coming up</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/inbox.png" alt="Inbox in Night and Dawn: an approval waiting at the top and job reports below"><br><b>Inbox</b>: what needs you, and your jobs' reports</td>
    <td align="center"><img src="docs/images/settings.png" alt="Settings in Night and Dawn: grouped rows in glass cards with tinted icons"><br><b>Settings</b>: every option, in glass</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/magpie.png" alt="The Magpie page in Night and Dawn: usage cards and charts"><br><b>Magpie</b>: usage, accounts and the gateway</td>
    <td align="center"><img src="docs/images/watch.png" alt="Luna on four Wear OS watches: home, the chats, listening and a ring"><br><b>Wear OS</b>: talk, pick a chat and answer a ring</td>
  </tr>
</table>

## Features

**Chat**
- Streaming replies with Markdown, syntax-highlighted code, TeX math, reasoning and tool activity
- One live status line for the task at work, with its plan and the running tool
- Send while the agent works: steer the running reply, queue the next prompt, or stop and send
- Select any part of a reply to comment on, explain or ask about on the side
- Copy, edit, regenerate or branch from any message; every chat keeps its unsent draft
- A prompt that may not have arrived can be checked, resent or edited; nothing resends by itself
- Model, thinking level, fast mode and profile per chat, with starred and recent models
- Photos, camera, files and PDFs; pictures and files the agent sends back

**Talk**
- The Talk button in the dock starts a hands-free voice chat; the moon listens, thinks and speaks
- Live voice calls, with captions
- Dictation, on the device or through the gateway

**Today and Inbox**
- Today: the daily brief from your scheduled job, tonight's moon, and what your scheduled jobs do next
- Inbox: approvals and questions waiting at the top, and the reports your scheduled jobs send, newest first

**Control**
- Approvals, questions, sudo, secret and password-manager prompts, also from a notification
- Subagents, background processes and checkpoints: watch, stop and restore
- A chat's cost, token use and what fills its context window

**Organize**
- Sessions with search, pins, projects, archive, export and Running / Needs you filters
- Bots and rooms: chat with each bot, follow their exchanges, and @mention them in a room
- Scheduled jobs: create, edit, pause and run them, and open each run as a chat
- Capabilities: turn skills, toolsets and MCP servers on or off, and test a server
- Config: change Hermes's own settings, or each bot's, by section or by search, or edit config.yaml
- Insights: cost, sessions and tokens by day, and the models, tools and skills used most
- Magpie pages: usage, accounts and gateway dashboards, when your gateway runs the magpie-stats plugin

**Stay connected**
- Notifications when a turn finishes or needs you, with inline approve, answer and reply
- Optional end-to-end encrypted push from outside your network, without Google services
- Several saved gateways, each kept signed in
- An encrypted offline copy of recent chats, readable while the gateway can't be reached
- App lock with fingerprint, face or screen lock
- Wear OS and Pebble watches: talk to Hermes, pick a chat, and ring along with the phone when the agent needs you

The full feature list, and what's planned, is in the [roadmap](docs/ROADMAP.md).

## Getting started

### What you need

| | |
|---|---|
| **Hermes Agent** | Hermes Agent 0.22.0 or newer (tested to 0.23.4), with the dashboard running (`hermes dashboard`) and reachable from your phone. On an older version Luna still connects, and says to run `hermes update`. |
| **Network** | The same Wi-Fi, [Tailscale](https://tailscale.com), or an `https://` address. Luna warns before it would send a password over the internet unencrypted. Gateways behind Cloudflare Access are supported with a service token. |
| **Sign-in** | A dashboard username and password, or browser sign-in on SSO/OIDC gateways. |
| **To build** | JetBrains Runtime 25 (Android Studio's bundled JBR is one; Gradle downloads it when none is found) and the Android SDK with API 37. |

### Build and install

Luna isn't published anywhere, so build it from this repository. Install the debug build on a phone connected
with USB debugging (Android 8.0 or newer):

```bash
./gradlew :androidApp:installFullDebug
```

`full` includes the Wear OS link through Google Play Services; `foss` leaves it out and keeps Pebble support
(`./gradlew :androidApp:assembleFossDebug`). Luna installs as its own app, `io.github.suppertomato.luna`, beside the
original Kyllene app if you have it.

### Connect to your gateway

1. Open Luna and tap **Get started**.
2. Enter your gateway's address, the one your `hermes dashboard` answers on.
3. Sign in with your dashboard username and password, or in the browser on an SSO gateway.

If something doesn't connect, **Settings → Check connection** tests the server, the sign-in and the live
connection one at a time and says what to fix.

### Watches

- **Wear OS:** build `./gradlew :wearApp:assembleDebug` and install the APK on the watch; it talks through Luna on
  the phone.
- **Pebble:** build the watchapp with pebble-tool (`cd pebbleApp && pebble build`) and open the `.pbw` on the phone,
  and the Pebble app installs it on the watch. It works on every Pebble with a microphone and needs no setup beyond
  Luna being signed in on the phone. What it does, and how, is in [pebbleApp/README.md](pebbleApp/README.md) and
  [docs/pebble.md](docs/pebble.md).

### The desktop app

Run the experimental desktop app, or package it (an MSI on Windows, a DMG on macOS, a DEB on Linux):

```bash
./gradlew :desktopApp:run
```

```bash
./gradlew :desktopApp:packageReleaseDistributionForCurrentOS
```

On Linux it installs as `luna`. A Flatpak recipe (`io.github.suppertomato.Luna`) is in
[docs/flatpak.md](docs/flatpak.md); you build that yourself too. For inline widgets and plugin pages, use the JBR
build with JCEF.

## Privacy

- Luna talks only to your gateway, with these exceptions, each under your control:
  - it asks GitHub whether a newer release exists (can be turned off in Settings);
  - it loads pictures embedded in replies when you tap them;
  - webpage previews automatically fetch up to three linked pages per completed reply and their
    thumbnails, without gateway cookies and never from addresses on your own networks, only if you
    allow it;
  - if you install the push plugin, notifications from outside your network go through ntfy,
    end-to-end encrypted and signed.
- Your sign-in and the offline copy of your chats are encrypted with a key held in the Android
  Keystore. App data is excluded from backups.
- No analytics, no tracking.
- Phone tools are off until you switch each one on in Settings → Phone tools. What a tool reads (your
  location, calendar, contacts, or steps, sleep and heart rate from Health Connect) goes only to your
  gateway's agent, in the chat that asked, when the agent calls it. Luna only reads health data, never
  writes it, and keeps none of it.

## Development

Want to contribute? Read [CONTRIBUTING.md](CONTRIBUTING.md) first. Source: <https://github.com/SupperTomato/luna>.

Run the host tests:

```bash
./gradlew :shared:core:testAndroidHostTest :shared:ui:testAndroidHostTest
```

CONTRIBUTING.md lists the full set CI runs.

### Project layout

```
shared/core          protocol, auth, network, repositories (no UI)
shared/designsystem  Moonlight: design tokens and components on Compose Unstyled
shared/ui            screens and view models (commonMain)
androidApp           Android host: Application, Activity, notifications, manifest
desktopApp           desktop host (experimental): the window, Escape as back
wearApp              Wear OS companion
pebbleApp            Pebble watchapp, in C (built with pebble-tool: `cd pebbleApp && pebble build`)
```

The gateway protocol notes are in [docs/hermes-protocol-research.md](docs/hermes-protocol-research.md).

### Previews and screenshots

The screenshots above are snapshot tests drawn from sample data, without a device. Each `*SnapshotsTest` in
`shared/ui/src/jvmTest` writes its Night and Dawn renders to `shared/ui/build/magpie-snapshots`, and
`LunaWearSnapshotsTest` in `wearApp` writes the watch's:

```bash
./gradlew :shared:ui:jvmTest --tests 'dev.hermeskotlin.ui.shell.LunaShellSnapshotsTest'
```

Every main screen also has a Compose `@Preview` drawn from sample data
(`LunaPreviews.kt` in [`shared/ui/.../ui/preview`](shared/ui/src/commonMain/kotlin/dev/hermeskotlin/ui/preview)), so it
shows in Android Studio without a gateway. Debug builds also include `PreviewGalleryActivity`, which shows
one scene full-screen:

```bash
adb shell am start -S -n io.github.suppertomato.luna/dev.hermeskotlin.android.PreviewGalleryActivity --es scene Reply --ez dark true
```

The scene names are the `PreviewScene` values in `LunaPreviews.kt`, such as `Reply`, `Working`,
`Approval`, `Subagents`, `Sidebar`, `Bots`, `Room`, `Models`, `Insights` and `Settings`.

> [!TIP]
> On Windows, if host tests fail with `Could not find or load main class Files\...`, your `PATH`
> contains a stray `"` character. Remove it from the environment variable.

### Names shared with the original app

Luna renamed its own identifiers, but a few names cross over to the gateway, and the original Kyllene app uses the
same gateway, so they keep their old names: the herald-push plugin and its protocol, the gateway's cron job markers,
sync folders and message markers, and the backup format. Luna still reads Kyllene's backups and its old
links.

## Credits

**Luna is based on [Kyllene](https://github.com/Giton22/kyllene) by Giton22 (MIT licence).** Thank you to everyone who built it:

**Maintainer:** [Giton22](https://github.com/Giton22)

**Contributors:** [StavenCross](https://github.com/StavenCross), [AlexGreenUK](https://github.com/AlexGreenUK),
[StefanoHernandez](https://github.com/StefanoHernandez), [Rockey011](https://github.com/Rockey011),
[faultoverload](https://github.com/faultoverload), [jcrabapple](https://github.com/jcrabapple),
[asmodaydoescoding](https://github.com/asmodaydoescoding), [goetterbote2342](https://github.com/goetterbote2342),
[oriolj](https://github.com/oriolj), [0rcasec](https://github.com/0rcasec), [guberm](https://github.com/guberm),
[matanrom](https://github.com/matanrom), [jaffer1979](https://github.com/jaffer1979),
[vdexter221](https://github.com/vdexter221), [smhc](https://github.com/smhc), [maxdewald](https://github.com/maxdewald),
[kiwipaulrob](https://github.com/kiwipaulrob), [humbledude](https://github.com/humbledude),
[crabiosa](https://github.com/crabiosa), [ZeroOttantotto](https://github.com/ZeroOttantotto),
[subhashhhhhh](https://github.com/subhashhhhhh), [rusty4444](https://github.com/rusty4444),
[lamahuissn-web](https://github.com/lamahuissn-web), [danno131313](https://github.com/danno131313),
[Aquillum](https://github.com/Aquillum) and [palominoz](https://github.com/palominoz)

**Supporters:** [dimitar-gif](https://github.com/dimitar-gif). Thank you!

### Support Kyllene's original author

Luna has no donations of its own. If Luna is useful to you, consider supporting Giton22, who created Kyllene, the app
Luna is based on:

- Give once on [Ko-fi](https://ko-fi.com/giton), or every month on [GitHub Sponsors](https://github.com/sponsors/Giton22).
- [Star Kyllene on GitHub](https://github.com/Giton22/kyllene).

## License

Luna is released under the [MIT License](LICENSE), which keeps Kyllene's copyright notice.

It's built to work with [Hermes Agent](https://github.com/NousResearch/hermes-agent) by Nous Research,
also MIT-licensed, and follows Hermes Desktop's behaviour and some of its wording so the two feel alike.
"Hermes" and "Hermes Agent" are names of Nous Research's project; Luna uses them only to say what it
works with. Icons are from [Lucide](https://lucide.dev) (ISC License). The Sora and Geist typefaces are under the
SIL Open Font License 1.1.
