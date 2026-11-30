# DSH for Android

A native Android client for [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness) (DSH). It pairs with the DSH running on your computer and turns the sessions you pick into a list of named chats, like a messenger full of your own agents.

Unofficial community project. Not affiliated with DeepSeek.

<p>
  <img src="docs/screenshots/home.png" width="24%" alt="Home list of pinned chats">
  <img src="docs/screenshots/chat.png" width="24%" alt="Chat with markdown and code">
  <img src="docs/screenshots/chat-tools.png" width="24%" alt="Chat with tool calls">
  <img src="docs/screenshots/picker.png" width="24%" alt="Picking a session from a folder">
</p>

The screenshots show the built-in demo data.

## What it does

- **Your own chat list.** Tap `+`, pick a folder, pick one of its sessions, give it a name and a colour. Only the sessions you pinned show up.
- **Native chat.** Kotlin and Jetpack Compose, no WebView. Markdown, code blocks, collapsed reasoning, tool calls as compact rows, history paging.
- **Live.** Replies stream in as the model writes them. Stop a running turn from the composer.
- **Attachments.** Add photos and files from the `+` button, or paste them: from the clipboard, or straight from the keyboard. Images go to the model as images, other files are uploaded to the host.
- **Pair once.** Paste or scan the pairing link from DSH Remote access. The device credential is encrypted with an Android Keystore key.
- **Demo mode.** "Try the demo" on the first screen runs the whole UI on made-up data, no DSH needed.

## Install

Download the APK from [Releases](../../releases) and install it, or with a phone on USB:

```bash
adb install -r DSH-0.2.0.apk
```

Release APKs are signed with a debug key. Android 10 or newer.

## Connect

1. On your computer open DSH, then **Remote access** (the phone icon next to Settings). It needs the `@linxin666/dsh-remote-web-ui` plugin.
2. Copy the pairing link. It is valid for 10 minutes.
3. Paste it into the app and tap **Connect**, or scan the QR code and open the link with DSH.

The app then reaches your computer through the same tunnel or LAN address the link points at.

## Build

Needs JDK 17 to 21 and the Android SDK (platform 36).

```bash
./gradlew :app:assembleRelease
```

```bash
./gradlew :app:testDebugUnitTest
```

There is an opt-in read-only test that runs the real client against a DSH on the same machine. It never sends a prompt:

```bash
DSH_LIVE=1 ./gradlew :app:testDebugUnitTest --tests '*LiveHostTest*'
```

## How it talks to DSH

The app speaks the same wire protocol as the DSH web client:

| | |
|---|---|
| Pairing | `POST <base>/api/pair/accept` with the token from the link, answers a device id |
| Calls | `POST <base>/remote/api/<endpoint>` with a `client-request` envelope |
| Streams | one WebSocket at `<base>/remote/api/remote.mux`, many logical streams |
| Auth | header `x-dsh-remote-device: <device id>` on every request |

Endpoints used: `session/list`, `session/follow`, `session/page`, `session/prompt`, `session/cancel`, `fileUploads/upload`.

Code map:

- `data/wire/`: credential, unary RPC, stream multiplexer
- `data/Transcript.kt`: folds follow frames and history pages into chat items
- `data/DshClient.kt`: the host API the UI uses
- `ui/`: Compose screens

The app does not open the `$events` stream. A client that holds it has to answer every tool approval request, and one that does not would stall approvals for all other clients.

## Status

Verified against a live DSH 0.2.0-rc.2: loopback login, session list, history, paging, and the full UI flow on an emulator.

Not yet verified on a real device: pairing through the tunnel, sending a prompt, uploading attachments, live streaming frames. They are implemented from the protocol as read from the DSH client code. Reports welcome.

Not there yet:

- approval and question cards
- image previews in the transcript (attachments show as named chips)
- voice input
- creating, renaming and archiving sessions on the host
- notifications for finished turns

## Privacy

The app talks only to the DSH host you pair it with. No analytics, no third-party services. The pinned list is stored in app-private preferences, the device credential is encrypted at rest, and backups are disabled.

## License

[MIT](LICENSE)
