# Data Model: 自分用ビルドの即時通知（FCM）

## 送り手（`push-sender/`）

### 設定 `~/.config/sumahoclaw-push/config.json`（権限 600。マスターが作る）

| 項目 | 例 | 説明 |
|---|---|---|
| `gatewayUrl` | `ws://127.0.0.1:18789` | Gateway の WebSocket |
| `gatewayToken` | （秘密） | 初回の接続に使う。機器のトークンをもらった後は無くてもよい |
| `serviceAccountFile` | `~/.config/sumahoclaw-push/fcm-service-account.json` | FCM の鍵（サービスアカウント）のパス。中身は送り手だけが読む |
| `listen` | `127.0.0.1:18791` | HTTP の受け口 |
| `allowedDevices` | `["<機器の id>"]` | 登録を許す端末の機器の id。無ければどの端末も登録できない（spec FR-013b） |

`projectId` はサービスアカウントの鍵の中の `project_id` を使う。

### 状態 `~/.local/state/sumahoclaw-push/`（権限 600。送り手が作る）

- `device.json`: 送り手自身の機器の鍵の組（Ed25519。`deviceId`・`publicKey`・`privateKey`）と、Gateway からもらった `deviceToken`
- `devices.json`: 登録された端末の一覧

```json
[{ "deviceId": "…", "fcmToken": "…", "contentKey": "…", "label": "Pixel 11 Pro", "registeredAt": 0, "lastSentAt": 0, "lastError": null }]
```

### メモリだけ

- `running`: 会話の key → 実行中か（応答の完了の判定。アプリの `Notifier.running` と同じ）
- `accessToken`: FCM の OAuth のトークンと期限
- `lastEventAt`: 最後に Gateway から出来事を受けた時刻（`/status`）

## アプリ

### 設定（`SettingsStore`。`push` の種類だけ使う）

即時通知のオン・オフは持たない。006 の「通知設定」（`notifications.enabled`）がオンなら登録し、オフなら外す（spec FR-020）。

| 項目 | 初期値 | 説明 |
|---|---|---|
| `pushSenderUrl` | null（＝ Gateway と同じ名前の 18791 番） | 送り手の URL |

### 端末内（SharedPreferences `push`）

| 項目 | 説明 |
|---|---|
| `registeredToken` | 最後に登録できた FCM の宛先（変わったら登録し直す） |
| `registeredSender` | 登録した送り手の URL（変わったら登録し直す） |
| `registeredAt` | 最後に登録できた時刻 |

本文の鍵（`contentKey`）は SharedPreferences ではなく、006 の接続情報と同じ暗号化した保存先（`SecretStore`）に置く。接続情報を消したら一緒に消す（spec FR-026）。

### 状態（画面に出す）

`PushStatus`: `Unavailable`（ストア版）/ `Off`（通知設定がオフ）/ `Registering` / `Registered(at)` / `Failed(reason)`。
`reason` は `SenderUnreachable`・`Forbidden`・`GatewayUnavailable`・`NoToken`。
送り手の `/status` の `gateway` と `lastEventAt` も添える。

### 接続の借り（`ConnectionLeases`）

006 の「つなぐ条件」（前にいる・常時接続・承認待ち・ダウンロード中）に 借り（`Notifier.withConnection`）を足す。即時通知を受けたとき・通知のボタンで決定を送るときだけ持つ。
