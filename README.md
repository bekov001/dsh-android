# DSH for Android

English | [简体中文](README.zh-CN.md)

[![Build](https://github.com/bekov001/dsh-android/actions/workflows/build.yml/badge.svg)](https://github.com/bekov001/dsh-android/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/bekov001/dsh-android?label=release)](https://github.com/bekov001/dsh-android/releases/latest)
[![APK Size](https://img.shields.io/badge/APK-3.0%20MB-2dd4bf)](https://github.com/bekov001/dsh-android/releases/latest)
[![Kotlin + Compose](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF)](https://developer.android.com/compose)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

A native Android client for [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness) (DSH). It pairs with the DSH running on your computer and turns the sessions you pick into a list of named chats — like a messenger full of your own AI agents.


<p align="center"><img src="docs/hero.png" alt="DSH for Android: pinned agents, a question card and a chat with markdown and code"></p>

> **Try it in 10 seconds:** Download the [latest APK (3.0 MB)](https://github.com/bekov001/dsh-android/releases/latest) and tap **"Try the demo"** on the first screen — no DSH host needed to explore the UI.

<details>
<summary>More screenshots (built-in demo data)</summary>
<p>
  <img src="docs/screenshots/home.png" width="24%" alt="Home list of pinned chats">
  <img src="docs/screenshots/chat.png" width="24%" alt="Chat with markdown and code">
  <img src="docs/screenshots/chat-tools.png" width="24%" alt="Chat with tool calls">
  <img src="docs/screenshots/question.png" width="24%" alt="An agent question as a card">
</p>
<p>
  <img src="docs/screenshots/agent-mode.png" width="24%" alt="Agent mode switch in the chat menu">
  <img src="docs/screenshots/picker.png" width="24%" alt="Naming a pinned chat and picking its face">
  <img src="docs/screenshots/settings.png" width="24%" alt="Settings with theme and accent colour">
</p>
</details>

## Why another mobile client?

| | **DSH for Android** | Mobile Web UI / WebView | On-device Linux / proot |
|---|---|---|---|
| **UI Architecture** | Pure Kotlin + Jetpack Compose (a web view only inside visualize cards) | Browser / WebView wrapper | Bundled Ubuntu + Node + WebView |
| **APK Size** | **3.0 MB** | 10–40 MB (or 7+ MB web bundle) | 500 MB – 1 GB+ |
| **Mental Model** | Messenger: pin only the sessions you use as named chats | Desktop IDE layout squeezed onto a phone | Full local environment on phone |
| **Android IME & Scrolling** | Native Compose keyboard & smooth scrolling | Frequent IME / viewport quirks | Same as WebView |
| **Telemetry / Relay** | Direct to your paired host, zero analytics | Depends on wrapper | Local |

## What it does

- **Your own chat list.** Tap `+`, pick a folder, pick one of its sessions, give it a name and a colour. Only the sessions you pinned show up — e.g. *Executive Assistant*, *Researcher*, *Finance* instead of a deep tree of session titles.
- **Native chat.** Pure Kotlin and Jetpack Compose. Markdown, code blocks, collapsed reasoning, tool calls as compact rows, and history paging.
- **Live streaming.** Replies stream in as the model writes them, with a stop button right in the composer.
- **Visualize cards.** A schedule, chart or diagram the agent draws with the [visualize](https://github.com/Nagi-ovo/dsh-visualize) plugin shows in the chat as a card sized to its content; tap its title to open it full screen. A card laid out for a desktop column, too wide for the phone, is scaled down until all of it fits. The items of a checklist tick on a tap, and the ticks are the same on the phone and on the computer; made without a connection, they wait on the phone and go out later. A page-sized one, such as a quiz or a dashboard, opens from its row. The plugin on your computer builds the card's document and the app draws it in a locked-down web view, the only one in the app. Needs a plugin build that serves `/api/dsh-visualize/frame`; without it a card stays a tool row. Ticks need one that also serves `/api/dsh-visualize/ticks`.
- **File links.** A file a reply links to, by a path relative to the session's folder or a full one, opens on the phone: code and text at the line the link names, markdown laid out, a folder as a list, a picture in the photo viewer. A PDF, document, archive, sound or video is copied over and handed to the app that opens it, and any file can be shared.
- **Question cards.** When an agent asks you something, the options show as a card above the composer, like a quiz: tap one, pick several, or type your own answer.
- **Notifications.** A chat you pinned notifies you when it finishes a reply or asks a question, also while the app is closed. Tap to open that chat. Turn it off in Settings.
- **Agent mode.** Turn it on for a chat from its menu. That chat stops notifying you after every reply and speaks up only when the agent pings you or asks something. Give it a job like “check the build every 10 minutes and ping me when it is green”. Needs the small host plugin in [`host/dsh-ping`](host/dsh-ping) and, for timers, DSH Schedule.
- **Model per chat.** The chat header shows the model a chat runs on. Switch it, and its reasoning effort, from the chat's ⋮ menu; the list is every model your DSH can route to, grouped by provider.
- **Dictation.** With the message field empty, the send button turns into a mic. Speak, tap done, and the text lands in the field, ready to edit and send. Speech to text runs on your computer through the [dsh-voice](https://github.com/GooDAnDReaDY/dsh-voice) plugin, so its keys and local engines stay there; the phone only records (AAC, about 4 KB a second). The mic shows up only when the plugin answers.
- **Faces and colours.** Each pinned chat gets a random face; tap the face while naming it for another. Settings has the theme and an accent colour for buttons and links.
- **Attachments.** `+` adds files, gallery photos or a new photo from the camera, and pasting an image or a file into the message field attaches it too. Images reach the model as images; other files are uploaded to the host. Photos you send and local images in replies show in the chat; tap one to zoom.
- **Offline reading.** The last 30 messages of each pinned chat are saved on the phone. A chat opens with them at once and still reads with no connection; the header says when the computer can't be reached, and the live transcript takes over when it can.
- **Pair once.** Paste or scan the pairing link from DSH Remote access. The device credential is encrypted at rest with an Android Keystore key.
- **Demo mode.** "Try the demo" on the first screen runs the full UI on built-in sample data so you can inspect it before pairing.

## Install

Download the APK from [Releases](https://github.com/bekov001/dsh-android/releases/latest) and install it, or via USB:

```bash
adb install -r DSH-0.7.1.apk
```

Requires Android 10 or newer. Current preview APKs are signed with a debug key.

## Connect

1. On your computer open DSH, then **Remote access** (the phone icon next to Settings). Currently connects via the `@linxin666/dsh-remote-web-ui` plugin.
2. Copy the pairing link (valid for 10 minutes).
3. Paste it into the app and tap **Connect**, or scan the QR code and open the link with DSH.

The app talks directly to your computer through the same tunnel or LAN address the link points at.

## How it talks to DSH

The app speaks the same wire protocol as the DSH remote web client:

| | |
|---|---|
| Pairing | `POST <base>/api/pair/accept` with the token from the link, returns a device id |
| Calls | `POST <base>/remote/api/<endpoint>` with a `client-request` envelope |
| Streams | one WebSocket at `<base>/remote/api/remote.mux`, many logical streams |
| Auth | header `x-dsh-remote-device: <device id>` on every request |

Endpoints used: `session/list`, `session/follow`, `session/page`, `session/prompt`, `session/cancel`, `fileUploads/upload`.

Code map:

- `data/wire/` — encrypted credential storage, unary RPC, WebSocket stream multiplexer
- `data/Transcript.kt` — folds live follow frames and history pages into chat items
- `data/DshClient.kt` — host API consumed by the UI
- `ui/` — Jetpack Compose screens

Replies and questions come from the read-only `session/control` stream: the `turnOutline` projection gets its reply when a turn ends, and the `userQuestions` projection lists the question calls an agent waits on. Answers go to `userQuestions/answer`. In the background a foreground service of type `remoteMessaging` keeps that stream open and shows one silent notification.

The app does not open the `$events` stream. The host asks every client holding it to answer tool approvals in turn, and a phone that drops its connection mid-request would fail the approval. So approvals are answered on the computer; the chat shows that one is waiting and how it was decided.

## Build

Needs JDK 17 to 21 and the Android SDK (platform 36).

```bash
./gradlew :app:assembleRelease
./gradlew :app:testDebugUnitTest
```

Opt-in read-only integration test against a local DSH host (never sends a prompt):

```bash
DSH_LIVE=1 ./gradlew :app:testDebugUnitTest --tests '*LiveHostTest*'
```

## Status & Roadmap

Verified against a live DSH host (`0.2.0-rc.2`): pairing, session list, history paging, sending prompts, and live streaming frames on Android.

Planned next:

- [x] Question cards
- [x] Visualize cards: schedules, charts and diagrams the agent draws
- [ ] Answering tool approvals on the phone
- [x] Agent mode with pings (`host/dsh-ping`)
- [x] Switching a chat's model and reasoning effort
- [x] Settings: theme, accent colour, notifications
- [x] Image and file attachments
- [x] Image previews in the transcript
- [ ] Stock `dsh web` / `@deepseek-ai/dsh-client-remote-connection` and `@linxin666/dsh-remote-bridge` protocol support
- [x] Notifications for finished replies and questions
- [x] Voice input through `dsh-voice` on the host
- [x] Offline reading of recent messages
- [ ] Creating, renaming and archiving sessions on the host

Bug reports, protocol notes, and PRs are welcome!

## Privacy

The app talks only to the DSH host you pair it with. No analytics, no telemetry, no third-party servers. The pinned chat list lives in app-private preferences, the saved messages in app-private files, the device credential is encrypted with Android Keystore, and cloud backups are disabled.

## License

[MIT](LICENSE)
