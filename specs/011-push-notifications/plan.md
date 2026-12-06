# Implementation Plan: 自分用ビルドの即時通知（FCM）

**Branch**: `011-push-notifications`（ブランチは切らず main で進める） | **Date**: 2026-12-06 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/011-push-notifications/spec.md`

## Summary

ビルドを `store`（既定・Play に出す）と `push`（自分用）の 2 つの flavor に分け、Firebase の部品と Firebase に依存するコードを `push` だけに入れる。
Gateway のマシンに依存なしの Node の常駐「送り手」（`push-sender/`）を置く。送り手は operator として Gateway につなぎ、006 と同じ出来事
（応答の完了・承認待ちと解決・自動化の失敗）を拾い、種類と識別子に、端末の鍵で暗号化した本文を添えて FCM で端末へ送る。端末は本文を解いて、
つながずに 006 と同じ形の通知を出す（解けなければ一時的に Gateway につないで取る）。端末の宛先は、アプリの機器の鍵で署名して送り手の HTTP の受け口に登録する。
OpenClaw には手を入れない。調査は [research.md](./research.md)。

## Technical Context

**Language/Version**: アプリは Kotlin 2.4.21・JVM 21（既存）。送り手は Node.js 22 以上（ES モジュール）

**Primary Dependencies**: アプリの `push` だけ Firebase BoM ＋ `firebase-messaging`、ビルド時に `google-services` プラグイン（要承認。research の表）。
送り手は依存なし（組み込みの `WebSocket`・`fetch`・`node:crypto`・`node:http`）

**Storage**: アプリは `SettingsStore` に 2 項目、SharedPreferences `push`。送り手は `~/.config/sumahoclaw-push/`（設定）と `~/.local/state/sumahoclaw-push/`（状態）。data-model

**Testing**: アプリは JUnit 4（`PushManager` の判定・登録の署名の文・メッセージの読み取り）。送り手は `node --test`（判定・署名の検証・FCM の応答の扱い・偽の Gateway との接続）

**Target Platform**: Android 13 以上（Play 開発者サービスのある端末）。送り手は Linux（systemd のユーザーサービス）

**Project Type**: mobile-app ＋ 小さな常駐（同じリポジトリ）

**Performance Goals**: 出来事から通知まで 5 秒以内（SC-001）。常時接続オフの待ち受けで 1 時間 0.5% 以下（SC-003）

**Constraints**: ストア版に Firebase を混ぜない（FR-002・SC-004）。FCM の本文は端末の鍵で暗号化する（FR-011・R13）。OpenClaw を改造しない。
鍵・設定ファイルをリポジトリに入れない（FR-005）

**Scale/Scope**: flavor 2・送り手 1（約 600 行）・アプリの新規 6 ファイル前後・設定の 1 行。ストーリー 4、要件 FR-001〜025

## Constitution Check

| 原則 | 判定 | 根拠 |
|---|---|---|
| I. 動きの心地よさ | 適合 | 画面に動きを足さない |
| II. AGENTS.md | 適合 | 設定は `ListItem`（2.7）。文言は `strings.xml` と訳（3） |
| III. Gateway が唯一の正 | 適合 | 送り手は Gateway の出来事と `chat.history` を写すだけ。端末は通知を出すだけで、会話の正は Gateway のまま |
| IV. 安全 | 適合 | FCM の本文は端末ごとの鍵で暗号化し、Google から読めない。登録は機器の鍵の署名と Gateway の接続中の機器で確かめる。送り手は tailnet の外に出さない。鍵はリポジトリの外 |
| V. 状態を失わない | 適合 | 同じ ID・署名で上書きし、設定・接続先を保つ |
| VI. 簡潔さ | 注意 | 常駐を 1 つ増やす。依存なし・OpenClaw 無改造・006 の通知の部品を使い回して最小にする（Complexity Tracking） |
| VII. 持ち歩く道具 | 適合 | つなぎっぱなしにせず即時に知る、が目的 |

設計後の再確認: 変わらず。

## Project Structure

### Documentation (this feature)

```text
specs/011-push-notifications/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── fcm-message.md      # 送り手 → 端末
│   └── sender-http.md      # 端末 → 送り手
└── tasks.md
```

### Source Code (repository root)

```text
app/
├── build.gradle.kts                          # flavor（store / push）、push だけ Firebase、google-services の設定が無いときの止め方
├── src/main/kotlin/jp/miyavi/android/sumahoclaw/
│   ├── core/push/
│   │   ├── PushMessage.kt                   # 新規: FCM の data の読み取り（純粋）
│   │   ├── PushManager.kt                   # 新規: 受けたら一時的につないで 006 の通知を出す（R9）
│   │   ├── PushRegistration.kt              # 新規: 送り手への登録（署名の文・HTTP）と状態
│   │   └── PushPlatform.kt                  # 新規: flavor ごとの実装の入口（interface）
│   ├── core/notify/Notifier.kt              # notifyReply などを PushManager から呼べるように切り出す。接続の借り
│   └── feature/settings/NotificationSection.kt  # 即時通知の行（push だけ）
├── src/store/kotlin/.../core/push/PushPlatforms.kt      # 何もしない（NoPushPlatform）
├── src/push/
│   ├── AndroidManifest.xml                   # FirebaseMessagingService
│   ├── google-services.json                  # .gitignore（ビルドする人が置く）
│   └── kotlin/.../core/push/
│       ├── PushPlatforms.kt                  # FCM の宛先を取る
│       └── SumahoFirebaseService.kt          # onNewToken・onMessageReceived
└── src/test/kotlin/.../core/push/PushMessageTest.kt, PushRegistrationTest.kt
push-sender/
├── README.md                                 # 置き方・設定・systemd・tailscale serve
├── package.json                              # "type": "module"、依存なし
├── sender.mjs                                # 入口（設定を読む → 接続 → 受け口 → 送る）
├── lib/gateway.mjs                           # Gateway の operator の接続（Ed25519・v3・つなぎ直し）
├── lib/detect.mjs                            # 出来事 → 送るもの（純粋。R4）
├── lib/fcm.mjs                               # OAuth（JWT RS256）と HTTP v1 の送信
├── lib/registry.mjs                          # 端末の宛先の保存
├── lib/http.mjs                              # /register・/unregister・/status・/test（R7）
├── sumahoclaw-push.service                   # systemd のユーザーサービス
└── test/*.test.mjs
scripts/release.sh                            # store のタスクだけ・Firebase が混ざっていないかの確かめ（R12）
```

**Structure Decision**: Firebase に依存するのは `src/push/` の 2 ファイルだけにし、判定・通知・登録は main に置いて単体テストする。
送り手は Android と独立した `push-sender/` に置き、OpenClaw のパッケージには触れない。

## Complexity Tracking

| 逸脱 | なぜ必要か | より単純な案を退けた理由 |
|---|---|---|
| 常駐の送り手を 1 つ増やす | Gateway は FCM を送れず、プラグインでは承認待ちを拾えない（R4） | Gateway の改造は版を上げるたびに手直しが要る。中継サーバーは利用者 1 人には過剰 |
| ビルドを flavor で 2 つに分ける | ストア版に Firebase を混ぜない（FR-002） | 1 つのビルドで実行時に切り替えると、ストア版に Firebase の部品が入る |
