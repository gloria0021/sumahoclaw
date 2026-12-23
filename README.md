# SumahoClaw

English | [日本語](README.ja.md)

An unofficial Android client for [OpenClaw](https://github.com/openclaw/openclaw), built to make AI coding with OpenClaw comfortable on a phone. The UI is designed around the file tree, file viewer, terminal, and easy parallel development with worktrees.
> This app does not aim to cover all OpenClaw features.

https://github.com/user-attachments/assets/460b1cbb-cf53-4374-a51c-96633a2e692d

## Supported versions

- OpenClaw Gateway: 2026.12.10 recommended (tested). Older Gateways are designed to work for the core features but have not been tested with 0.7.0; features they lack (such as reactions) are hidden
- Android 13 or later

## Features

A native app with Material 3 Expressive design.

### Themes

| Theme name | Light | Dark |
| --- | --- | --- |
| OpenClaw | <img src="docs/media/theme-openclaw-light.png" width="220" alt="OpenClaw — light"> | <img src="docs/media/theme-openclaw-dark.png" width="220" alt="OpenClaw — dark"> |
| Monochrome | <img src="docs/media/theme-monochrome-light.png" width="220" alt="Monochrome — light"> | <img src="docs/media/theme-monochrome-dark.png" width="220" alt="Monochrome — dark"> |
| Dynamic (Wallpaper) | <img src="docs/media/theme-dynamic-light.png" width="220" alt="Dynamic Color — light"> | <img src="docs/media/theme-dynamic-dark.png" width="220" alt="Dynamic Color — dark"> |
| Custom | <img src="docs/media/theme-custom-light.png" width="220" alt="Custom — light"> | <img src="docs/media/theme-custom-dark.png" width="220" alt="Custom — dark"> |

### Connection

Enter your Gateway URL and token, then approve the connection. Tailscale is recommended.

<p>
  <img src="docs/media/gateway-connection.png" width="220" alt="Gateway connection screen">
</p>

### Side panel

- Switch between Chat and Dev modes with a long press.
- Check Git diffs, branches, and worktrees in Dev mode.
- Quickly switch between up to four agents using tabs.
- Search across your chats by keyword.
- (Experimental) Turn the top of the panel into a [virtual office](#virtual-office-experimental).

<p>
  <img src="docs/media/side-panel-chat.png" width="220" alt="Chat list">
  <img src="docs/media/side-panel-dev.png" width="220" alt="Sessions grouped by project">
  <img src="docs/media/side-panel-agent-settings.png" width="220" alt="Settings for agents shown in the side panel">
</p>

### Session view

- View session conversations and access features from the session menu.
- Switch models and reasoning effort, and check usage, host memory, and disk space. Models are grouped by provider. Check usage limits for ChatGPT, Claude, and Antigravity in both the side panel and the session sheet.
- Scroll back through older messages and search within a chat by keyword.
- Reply to agent messages or react with ✅ or ⏳. Tap a quoted reply to jump back to the original message.
- Preview PDF and HTML attachments up to 5 MB in chat. Tap a preview to read and zoom in full screen.
- Messages from other chats and automations show the sender's face and name.
- Check the working folder's Git history with a graph.

<p>
  <img src="docs/media/session-menu.png" width="220" alt="Session menu">
  <img src="docs/media/session-model-usage.png" width="220" alt="Model, usage, and host resources">
</p>

### Virtual office (experimental)

- The agents in the side panel (up to four) appear as characters. Choose from 20 looks: people, dogs, cats, and unique characters.
- While a session is running, its agent works at their own desk; with unread replies, it reads mail or takes a break.
- The lighting follows the time of day.
- An OpenClaw Control UI plugin (`office-plugin/`) shows the office large on the web, and can turn a day of activity into a fast-forward video.
- Tap a character to zoom in on it.

<p>
  <img src="docs/media/virtual-office-day.png" width="220" alt="Virtual office by day: two agents working at their desks while two others chat">
  <img src="docs/media/virtual-office-night.png" width="220" alt="Virtual office at night: one agent working at a desk while two sleep in the nap room">
</p>

### Files, terminal, and parallel development

- Browse file dates and sizes in the file tree, upload files, and create files and folders.
- View, edit, and delete files in the file viewer.
- Use the terminal. Tap a URL in the output to open it in your phone's browser; login codes appear in a banner.
- Sign in to Claude from Settings.
- Quickly create a worktree with the parallel development button.
- When you finish parallel development, choose to request a merge or discard the work.

<p>
  <img src="docs/media/file-tree-menu.png" width="220" alt="File tree and actions">
  <img src="docs/media/file-editor.png" width="220" alt="File viewer and editor">
  <img src="docs/media/terminal.png" width="220" alt="Terminal">
  <img src="docs/media/parallel-work-create.png" width="220" alt="Create a worktree for parallel development">
  <img src="docs/media/parallel-work-finish.png" width="220" alt="Finish parallel development: merge or discard">
</p>

### Agent settings

View agent details, personality, and skills.

<p>
  <img src="docs/media/agent-overview.png" width="220" alt="Agent overview">
  <img src="docs/media/agent-persona.png" width="220" alt="Agent persona files">
  <img src="docs/media/agent-skills.png" width="220" alt="Skill management">
</p>

### Automations

View, edit, and run automations. Build schedules by picking a frequency and times.

<p>
  <img src="docs/media/automation-list.png" width="220" alt="Automation list">
  <img src="docs/media/automation-details.png" width="220" alt="Automation details and execution settings">
</p>

### Home screen shortcuts

Create and edit shortcuts to agents and sessions for quick access from your home screen.

<p>
  <img src="docs/media/launcher-shortcuts.png" width="220" alt="Launcher shortcuts">
  <img src="docs/media/launcher-shortcut-editor.png" width="220" alt="Shortcut editor">
</p>

## Claws Office (OpenClaw Control UI plugin)

https://github.com/user-attachments/assets/f14a659f-097e-4222-b9a5-7e4325429849

A plugin that shows the app's virtual office as a large "Office" page in the OpenClaw Control UI on the web ([`office-plugin/`](office-plugin/README.md)). It uses the same room, characters, and motion as the app.

- While an agent is running a chat or an automation, it works at its desk; with unread replies, it reads mail or takes a break. The lighting follows the time of day.
- A console-style log at the top shows who ran which session or job. The right column shows each agent's face and description.
- From the settings button at the top right, choose which agents appear (up to four), their order, and their characters. Your choices are saved on the Gateway and also apply to the tabs and the office in the SumahoClaw app.
- "Activity replay" rebuilds the agents' activity for a chosen date and time range from the Gateway's records, plays it back at 720× speed, and can export a 1920×1080 MP4. It reads only session and job names and times, not message contents (check that your session names are fine to share before publishing a video).

### Install

Requirements: OpenClaw Gateway 2026.12.4 or later (with the `openclaw` command on the Gateway host), Node.js 22 or later, and npm.

On the Gateway host:

```bash
git clone https://github.com/gloria0021/sumahoclaw.git
cd sumahoclaw/office-plugin
npm install
npm run build
openclaw plugins install "$PWD" --force
```

Then open "Office" from the "…" menu in the Control UI sidebar (URL: `/plugin?plugin=claws-office&id=office`). If it does not appear, try Settings → Plugins → Details → "Reload plugin UI".

To update, run `git pull`, then `npm install`, `npm run build`, and `openclaw plugins install "$PWD" --force` again. The plugin API is still experimental in OpenClaw, so check that the page opens after updating OpenClaw. Without the plugin, the app's virtual office keeps working on the device alone.

## Instant push notifications (set it up yourself)

The Play Store and GitHub Release builds (flavor `store`) contain no Firebase code. They receive notifications over a persistent connection to the Gateway.

To get instant notifications (replies, approval requests, automations) through Firebase Cloud Messaging (FCM) without keeping the connection open, build the `push` flavor yourself and run the "sender" ([`push-sender/`](push-sender/README.md)) on the Gateway host. No OpenClaw changes are needed: the sender connects to the Gateway as an operator and encrypts notification bodies with a per-device key, so Google cannot read them.

### 1. Set up Firebase

1. Create a project in the [Firebase console](https://console.firebase.google.com/) and register the Android app `jp.miyavi.android.sumahoclaw` (and `jp.miyavi.android.sumahoclaw.debug` for debug builds).
2. Download `google-services.json` and place it at `app/src/push/google-services.json` (ignored by Git).
3. Under Project settings → Service accounts, generate a private key (JSON) and place it on the Gateway host at `~/.config/sumahoclaw-push/fcm-service-account.json` (mode 600).

### 2. Build and install the app

```bash
./gradlew installPushDebug     # debug build (installs as a separate app; no signing setup needed)
./gradlew installPushRelease   # release build (needs a signing key)
```

For the release build, set your own key with `SUMAHOCLAW_STORE_FILE`, `SUMAHOCLAW_STORE_PASSWORD`, `SUMAHOCLAW_KEY_ALIAS`, and `SUMAHOCLAW_KEY_PASSWORD` in `~/.gradle/gradle.properties`. It uses the same application ID as the store build, so if you installed SumahoClaw from the Play Store or GitHub Release, uninstall it first (the signatures differ).

### 3. Run the sender (on the Gateway host)

The sender needs Node.js 22 or later and has no dependencies. Create `~/.config/sumahoclaw-push/config.json` (folder mode 700, file mode 600):

```json
{
  "gatewayUrl": "ws://127.0.0.1:18789",
  "gatewayToken": "<your Gateway token; used only for the first connection>",
  "serviceAccountFile": "~/.config/sumahoclaw-push/fcm-service-account.json",
  "listen": "127.0.0.1:18791",
  "allowedDevices": []
}
```

```bash
node push-sender/sender.mjs --check    # checks the config and keys, connects to the Gateway once, then exits
cp push-sender/sumahoclaw-push.service ~/.config/systemd/user/
# adjust the node path and repository location in ExecStart
systemctl --user daemon-reload && systemctl --user enable --now sumahoclaw-push
```

On first run, the Gateway may ask you to approve the sender's device. If so, approve it in the device list in the Control UI.

### 4. Turn on push notifications

The app registers with port 18791 on the same host name as the Gateway (`https://<gateway host>:18791/`). With Tailscale, expose the sender inside your tailnet only:

```bash
tailscale serve --bg --https=18791 http://127.0.0.1:18791
```

To protect the content key, the app registers only with a sender served over HTTPS with a valid certificate. It refuses `http://` and shows the reason in Settings. Even if you connect to the Gateway over `ws://`, serve the sender over HTTPS.

Turn on "Notification settings" in the app's Settings; it tries to register when it connects to the Gateway. The sender rejects a device it has not seen before and logs `add "<id>" to the config` (`journalctl --user -u sumahoclaw-push`). Add that id to `allowedDevices`, restart the sender, and register again from the instant notification row on the same screen. You can send a test notification from that row too.

See [`push-sender/README.md`](push-sender/README.md) for details and [`specs/011-push-notifications/`](specs/011-push-notifications/spec.md) for the design.

## Privacy Policy

[Privacy Policy](docs/privacy-policy.md) (Japanese / English)

## License

[MIT License](LICENSE)

Licenses of the bundled libraries, fonts, and icons are available in the app under Settings → About → Open source licenses. `reference/openclaw/` is a copy of source and documentation from [OpenClaw](https://github.com/openclaw/openclaw), covered by its own MIT License (`reference/openclaw/LICENSE`).
