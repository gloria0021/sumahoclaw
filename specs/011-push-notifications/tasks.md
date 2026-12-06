# Tasks: 自分用ビルドの即時通知（FCM）

**Input**: `specs/011-push-notifications/`（spec・plan・research・data-model・contracts・quickstart）

**Tests**: 判定・署名・メッセージの読み取りは純粋な関数にして単体テストを書く（憲章）。

`M` = `app/src/main/kotlin/jp/miyavi/android/sumahoclaw`、`T` = `app/src/test/kotlin/jp/miyavi/android/sumahoclaw`、`R` = `app/src/main/res`、`S` = `push-sender`

## Phase 1: Setup（ビルドの分け方）

- [x] T001 `app/build.gradle.kts`: flavor `dist` に `store`（既定）と `push`（`versionNameSuffix = "-push"`）。`pushImplementation` で Firebase BoM ＋ messaging。`google-services` プラグイン（`missingGoogleServicesStrategy = IGNORE`）。`push` のビルドの前に `app/src/push/google-services.json` が無ければ置き場所を示して止める。`gradle/libs.versions.toml` に版
- [x] T002 `.gitignore`: `app/src/push/google-services.json`
- [x] T003 `scripts/release.sh`: `lintStoreRelease`・`testStoreDebugUnitTest`・`assembleStoreRelease`・`bundleStoreRelease` と出力のパス。R12 の確かめ（依存の一覧・AAB の dex と資源）
- [x] T004 `AGENTS.md` 5 章・`MEMORY.md`（spec 003 にはタスク名の記述が無かった） の実機のインストールの指示（`installDebug` → `installStoreDebug`）を新しいタスク名に

## Phase 2: Foundational

- [x] T005 [P] `M/core/push/PushMessage.kt`: FCM の data を種類ごとの型に読む（contracts/fcm-message.md。知らない `v`・`kind`・古い `at` の扱い）
- [x] T006 [P] `T/core/push/PushTest.kt`（知らせ・暗号・登録の文・送り手の URL をまとめて）
- [x] T007 [P] `M/core/push/PushPlatform.kt`（interface: 宛先を取る・使えるか）と `app/src/store/.../PushPlatformImpl.kt`（何もしない）と `app/src/push/.../PushPlatformImpl.kt`（`FirebaseMessaging.token`）
- [x] T008 `M/core/notify/Notifier.kt`: 応答の通知（`notifyReply`）・承認の取り直し・自動化の失敗を、`PushManager` から 1 件ずつ呼べる形に切り出す。006 の動きは変えない
- [x] T009 `M/core/notify/Notifier.kt` と接続の方針: つなぐ条件に「借り」（`pushWake`）を足す（data-model）

## Phase 3: US4 自分用ビルドを作って入れる (P1)

- [x] T010 `S/package.json`・`S/lib/gateway.mjs`: operator の接続（`cli`/`cli`、Ed25519、v3 の署名、機器のトークンの保存、`tick` の見張り、つなぎ直し）
- [x] T011 [P] `S/lib/fcm.mjs`: サービスアカウントの JWT（RS256）→ アクセストークン（55 分使い回す）→ HTTP v1 の送信。`UNREGISTERED` で宛先を捨てる、`429`・`5xx` は 3 回まで
- [x] T012 [P] `S/lib/registry.mjs`: 端末の宛先の保存（権限 600）
- [x] T013 `S/lib/http.mjs`: `/register`・`/unregister`・`/status`・`/test`（contracts/sender-http.md。署名・時刻・`system-presence` の確かめ、8 KiB、1 分 10 回）
- [x] T014 `S/sender.mjs`・`S/sumahoclaw-push.service`・`S/README.md`: 入口、`--check`、systemd、tailscale serve の手順
- [x] T015 [P] `S/test/*.test.mjs`: 署名の検証・登録の拒否・FCM の応答の扱い・偽の Gateway との接続

## Phase 4: US1 応答の完了 (P1) 🎯 MVP

- [x] T015b [P] `S/lib/content.mjs` と `M/core/push/PushCrypto.kt`: 本文の暗号化と復号（AES-256-GCM、AAD、2,800 バイトの上限と切り方）。両方のテストで同じ試験の値（鍵・nonce・暗号文）を使い、送り手で作ったものを端末で解けることを確かめる（research R13）
- [x] T016 [P] `S/lib/detect.mjs`: `sessions.changed` の行の移り変わり → `reply`（初めて見た行では出さない。つなぎ直しは `sessions.list` で補う）。テスト
- [x] T016b `S/lib/content.mjs`: `chat.history` から冒頭を作る（006 の `replyToNotify`・`plainText` を写す。同じ試験の入力で同じ結果になることをテスト）、`agents.list` の名前
- [x] T017 `M/core/push/PushRegistration.kt`・`M/core/push/PushManager.kt`: 本文の鍵を作って `SecretStore` に保つ（FR-026）。署名の文（`sumahoclaw-push-v1|register|…|sha256(contentKey)|…`）・送り手の URL の既定（Gateway の https の origin ＋ `/sumahoclaw-push/`）・接続のたびと宛先が変わったときの登録。テストは `T/core/push/PushTest.kt`
- [x] T018 `M/core/push/PushManager.kt` と `app/src/push/.../SumahoFirebaseService.kt`・`app/src/push/AndroidManifest.xml`: 受けたら、常駐が動いていれば何もしない／本文を解けたらつながずに 006 の応答の通知／解けなければ借りを取って最大 8 秒つなぐ → 006 の応答の通知／だめなら題だけ。全体 15 秒（research R9・R13）

## Phase 5: US2 承認 (P1)

- [x] T019 `S/lib/detect.mjs`: `*.approval.requested` → `approval`（本文は 006 の `parsePendingApproval` と同じ項目）、`*.approval.resolved` → `approval-resolved`（ttl は期限まで）。テスト
- [x] T020 `M/core/push/PushManager.kt`: `approval` は本文から `PendingApproval` を作って承認の一覧に入れ、006 の通知に任せる（解けなければ一覧を取り直す）。`approval-resolved` はその通知を消す

## Phase 6: US3 自動化の失敗 (P2)

- [x] T021 `S/lib/detect.mjs`: `cron` の失敗 → `automation-failure`。テスト
- [x] T022 `M/core/push/PushManager.kt`: 本文から 006 の失敗の通知。解けなければ題だけ（`cron.runs` で取り直すのはやめた）

## Phase 7: 設定と仕上げ

- [x] T023 `M/feature/settings/NotificationSection.kt` と `R/values/strings.xml`: 即時通知の行（push だけ。状態・送り手の状態・テスト。スイッチは置かず「通知設定」に連動）。送り手の URL を変える画面は未実装（`SettingsStore.pushSenderUrl` だけ。既定は Gateway の URL から決める）。`scripts/translate-strings.py` で訳
- [x] T024 `README.md`: 自分用ビルドの作り方（`google-services.json` の置き場所、`installPushRelease`、送り手）
- [x] T025 `docs/design/screens.md`: 通知の設定の行が増えたこと
- [ ] T026 quickstart の確かめ（実機 1〜13）。結果を spec の Status に

## Phase 8: レビューの直し（CJ レビュー 2026-12-06）

- [x] T027 `S/lib/fcm.mjs`: 宛先を捨てるのは 404・`UNREGISTERED` だけ。`S/lib/content.mjs`・`S/sender.mjs`: 自動化の本文を縮め、data が 4,096 バイトを超えたら本文を外す（FR-013・FR-013a）
- [x] T028 `S/lib/http.mjs`・`S/sender.mjs`: 設定の `allowedDevices` に無い端末は登録できず、既存の登録からも除く（FR-013b）
- [x] T029 `M/core/push/PushManager.kt`・`M/core/notify/Notifier.kt`: つながっていても捨てず、応答の印で重ねない。印は表示し終えてから付ける。種類のオン・オフを先に見て、解けた承認はつながない（FR-023・FR-023a）
- [x] T030 `M/core/notify/ApprovalActionReceiver.kt`: つなげなかったときは「送れなかった」、見つからないときだけ「片付いた」（FR-024）
- [x] T031 `M/core/push/PushManager.kt`: どの入口でも登録の前に設定と許可を確かめ、解除は届くまで記録を残してやり直す
- [x] T032 再レビューの直し: 承認のボタンは一覧を読み終えて無いときだけ「片付いた」、全体 9.5 秒、送ったあと待ちきれなければ「確かめられなかった」。解除は成功したときだけ記録を消す。`--check` は登録を消さず、`allowedDevices` の未設定と空を分ける。本文を解けない応答の取り直しは結果を分け、題だけの時間を残す。宛先を捨てるのは `UNREGISTERED` だけ
- [x] T033 再々レビューの直し: 決定を送ったあと応答の前に接続が切れたときは、拒否と分けて「届いたか確かめられなかった」にする
