# Research: 自分用ビルドの即時通知（FCM）

調べた資料: インストール済みの OpenClaw 2026.11.13 の同梱資料（`docs/plugins/hooks/reference.md`、`docs/web/notifications.md`）、
同梱の参考ソース v2026.11.6（`reference/openclaw/docs/gateway/protocol/*.md`、`reference/openclaw/packages/gateway-protocol/src`）、
アプリの今の実装（`core/gateway`、`core/notify`）。2026-12-06。

## R1. ビルドの分け方

**Decision**: Android の product flavor を 1 次元（`dist`）で 2 つ作る。`store`（既定）と `push`。
Firebase の部品は `pushImplementation` だけで入れ、Firebase に依存するコードは `app/src/push/` にだけ置く。
`store` には同じ名前の何もしない実装を `app/src/store/` に置く。Firebase の設定は Google の `google-services` Gradle プラグインで読み、
設定ファイルは `app/src/push/google-services.json`（`.gitignore`）に置く。設定ファイルが無い種類はプラグインに無視させる（`missingGoogleServicesStrategy = IGNORE`）。
`push` のビルドを始める前に設定ファイルの有無を確かめ、無ければ置き場所を示して止める。

- `applicationId` は分けない（spec FR-003）。`push` は `versionNameSuffix = "-push"`（FR-004。Debug は `0.5.0-push-debug`）
- タスクの名前が変わる: `installDebug` → `installStoreDebug` / `installPushDebug`、`assembleRelease` → `assembleStoreRelease` など。
  `scripts/release.sh` はストア版のタスクだけを呼ぶ（FR-002）
- 設定ファイルは Firebase の説明では秘密ではないが、GitHub の利用者はそれぞれ自分の Firebase プロジェクトを使うので、リポジトリに置かない

**Alternatives considered**:
- Gradle のプロパティ（`-Psumahoclaw.push=true`）で切り替える: タスク名は変わらないが、マニフェストの差し替え（受け取りのサービス）に別モジュールか自前の仕組みが要る。
  `~/.gradle/gradle.properties` に書いたままにすると、リリースの手順でストア版に混ざる危険もある。flavor なら種類ごとに出力が分かれ、混ざったかを確かめやすい
- `google-services` プラグインを使わず、Gradle の中で設定ファイルを読んで `resValue` にする: 20 行ほどで書けるが、Firebase の標準の手順（「設定ファイルを置く」）から外れ、
  GitHub の利用者に説明が要る。プラグインはビルド時だけで、アプリの中身には何も足さない

## R2. 送り手の言語と形

**Decision**: Node.js（22 以上）の、依存なしの ES モジュール。置き場所は `push-sender/`。Gateway のマシンには OpenClaw のために Node が既にある。

- WebSocket の接続は Node の組み込みの `WebSocket`、Ed25519 の署名と RS256（FCM の鍵の署名）は `node:crypto`、HTTP は `fetch` と `node:http`。npm の依存を入れない
- systemd のユーザーサービスで常駐させる（`push-sender/sumahoclaw-push.service`。FR-012）
- 設定は `~/.config/sumahoclaw-push/config.json`、状態（機器の鍵・機器のトークン・端末の宛先）は `~/.local/state/sumahoclaw-push/`。どちらもリポジトリの外、権限 600
- テストは `node --test`

**Alternatives considered**: Kotlin（アプリの `GatewayClient` を使い回す）— JVM の常駐は重く、Android の依存（`android.*`・Tink の Android 版）を切り離す作業が要る。
Gateway のプラグイン — 承認待ちを拾えない（R4）。

## R3. 送り手の Gateway への接続

**Decision**: アプリと同じ形の operator として接続する。

- `client.id = "cli"`、`client.mode = "cli"`（`GATEWAY_CLIENT_IDS` は閉じた一覧で、独自の id は使えない。`gateway-client` / `backend` は Gateway 内部の制御用に予約されている）
- 機器の識別は Ed25519 の鍵の組。`deviceId` は公開鍵（生の 32 バイト）の SHA-256 の 16 進。`connect.challenge` の nonce に v3 の並び（`DeviceAuthPayload.buildV3` と同じ）で署名する
- `auth.token` は Gateway のトークン（初回）。`hello-ok.auth.deviceToken` を受け取ったら保存し、次から添える
- scopes は `operator.read` と `operator.approvals` だけ（`operator.write`・`operator.admin` は要らない）
- Gateway と同じマシンからループバック（`ws://127.0.0.1:<port>`）でつなぐ。ループバックの新しい機器は自動で承認されうる（`auth.md`「Pairing auto-approval is centered on direct local loopback connects」）。
  自動で承認されない設定なら、初回だけ Control UI で承認する
- `tick` が `tickIntervalMs × 2` 途絶えたら閉じてつなぎ直す（アプリと同じ）

## R4. 出来事の拾い方（アプリの 006 と同じ）

**Decision**: アプリの `Notifier` と同じ判定を送り手でも行う。

| 出来事 | 受け取るもの | 判定 |
|---|---|---|
| 応答の完了 | `sessions.subscribe` の後の `sessions.changed` | 同じ会話の行が「実行中 → 止まった」（`isRunCompleted`）。初めて見た行では出さない。つなぎ直したら `sessions.list` で前の状態を補う |
| 承認待ち | `exec.approval.requested` / `plugin.approval.requested` / `openclaw.approval.requested`（設定変更。2026-12-24） | そのまま |
| 承認の解決 | `exec.approval.resolved` / `plugin.approval.resolved` / `openclaw.approval.resolved` | そのまま（端末の通知を消すため） |
| 自動化の失敗 | `cron`（`action = finished`、`status = error`） | `automationFailure` と同じ |

- プラグインの仕組み（`api.on`）には、応答の完了の `agent_end` はあるが、承認待ちを拾う Observe の入口が無い（`docs/plugins/hooks/reference.md` の Hook catalog）。そのため使わない
- 自分が送った文の反映・開いている会話かどうか・種類ごとのオン・オフは、送り手では判定しない（端末の状態だから）。端末が受け取ってから判定する（spec FR-021）
- エージェントからの質問（`question.requested`）は 006 でも通知していないので、送らない

## R5. FCM に載せるもの

**Decision**: データだけのメッセージ（`notification` を付けない）、優先度 `HIGH`。種類と識別子は平文、本文は端末の鍵で暗号化して載せる（spec FR-011、R13）。詳細は [contracts/fcm-message.md](./contracts/fcm-message.md)。

- データだけにするのは、アプリが閉じていても `onMessageReceived` で受け、006 と同じ形の通知を自分で作るため
- 優先度 `HIGH` は Doze の端末にもすぐ届く。ただし Android は、HIGH で受けたのに通知を出さないことが続くと優先度を下げる。
  そのため送り手は「開いている会話」以外の理由では端末に送るのを控えず、端末は受けたら原則として何かを出す（出さないのは、開いている会話と、種類をオフにしたときだけ）
- `collapse_key` は出来事ごと（会話の key・承認の id）。圏外のあいだに溜まっても最後の 1 つだけ届く
- `ttl`: 応答の完了は 1 時間、承認待ちは承認の期限まで、自動化の失敗は 1 日

## R6. FCM への送り方

**Decision**: FCM HTTP v1（`POST https://fcm.googleapis.com/v1/projects/<project>/messages:send`）。
OAuth 2.0 のアクセストークンは、サービスアカウントの鍵で署名した JWT（RS256）を `https://oauth2.googleapis.com/token` に渡して取る。トークンは 1 時間有効なので、55 分まで使い回す。

- 応答の詳細が `UNREGISTERED` なら、その宛先を捨てる（FR-013）。詳細の無い 404・`INVALID_ARGUMENT`（中身が大きすぎる・形が違う）・`SENDER_ID_MISMATCH` では捨てない（2026-12-06 改訂。以前は 404 と `INVALID_ARGUMENT` でも捨てていた。CJ レビュー・再レビュー）
- data の合計（キーと値の UTF-8 のバイト数）が 4,096 を超えるなら、本文を外して送る（FR-013a）
- `429` / `5xx` は `Retry-After` に従って最大 3 回まで再送し、だめなら捨てる（古い通知を後で出さない）
- 鍵のファイルは送り手の設定でパスを指すだけで、送り手のコードもログも中身を出さない

## R7. 端末の宛先を送り手に渡す

**Decision**: 送り手が小さな HTTP の受け口（`POST /register`・`POST /unregister`・`GET /status`）を持ち、アプリがそこへ登録する。
登録はアプリの機器の鍵（Gateway への接続に使っている Ed25519）で署名し、送り手は次の 3 つを確かめて受け付ける。

1. `deviceId` が `publicKey` の SHA-256 と一致する
2. 署名が正しく、署名した時刻が前後 5 分以内（使い回しを防ぐ）
3. その `deviceId` が、今 Gateway につながっている operator の機器である（`system-presence` の行。`operator.read` で読める）

アプリは Gateway につながった直後に登録するので、3 は満たせる。Gateway のトークンも、別の合言葉も、送り手に `operator.pairing` も要らない。
詳細は [contracts/sender-http.md](./contracts/sender-http.md)。

**Alternatives considered**:
- 合言葉（送り手が作って、アプリに入力する）: 入力の手間と、合言葉の保管が増える
- `device.pair.list` で公開鍵を照らす: 送り手に `operator.pairing` が要る（ペアリングを変えられる権限を持たせたくない）
- Gateway を経由する（`system-event` など）: 宛先がエージェントの文脈やログに入る

## R8. アプリから送り手へ届く道

**Decision**: 送り手はループバック（`127.0.0.1:18791`）で待ち、Tailscale の serve で Gateway と同じ名前の 18791 番（`https://<名前>:18791/`）に出す。
アプリの既定の送り手の URL もそれ（`ws://` の Gateway では既定を決めない。本文の鍵を送るので https だけ。2026-12-11 改訂。以前は `http://<名前>:18791/`）。

- 改訂（2026-12-06）: 初めは 443 番の下の道（`/sumahoclaw-push/`）に出す案だったが、このマシンの 443 番は Gateway 側の serve（前景で動く別のプロセス）が持っている。
  そこへ道を足すと持ち主とぶつかるので、番号で分ける。18790 番には用途の分からない既存の serve の設定があるため、18791 番を使う

- 送り手を tailnet の外に出さない（Funnel は使わない）。tailnet の中でも、受け付けるのは R7 を満たす登録だけ
- `tailscale serve` の番号の追加は、Gateway のマシンの設定の変更なので、quickstart の手順に書き、実行はマスターの確認のあとにする
- Gateway を `ws://` の LAN で使っている場合も、送り手は https で出す（暗号化されない LAN の http には、本文の鍵を送らない。2026-12-11 改訂。以前は LAN のアドレスの 18791 番を http で待たせる案だった）

## R9. 受け取ったときのアプリの動き

**Decision**: `FirebaseMessagingService.onMessageReceived` から、main の `PushManager.handle(data)` を呼ぶ。

1. 種類ごとの通知がオフなら何もしない。つながっていても捨てない（2026-12-06 改訂。以前はつながっていれば何もしなかった。重ねないのは R10 の印で行う）
2. そうでなければ、接続を一時的に保つ「借り」を取り（006 の接続の方針に、前にいる・常時接続・承認待ち・ダウンロード中に並ぶ条件として足す）、つながるのを最大 8 秒待つ
3. つながったら、種類ごとに 006 と同じ道で通知する:
   - 応答の完了: `sessions.list` で会話の行を取り、`Notifier.notifyReply` と同じ処理（`chat.history` → `replyToNotify` → `showReply`）。同じ応答は重ねない（006 の `notified`）
   - 承認待ち: `ApprovalsRepository` の一覧を取り直す。一覧に出れば 006 の `syncApprovals` がそのまま通知する。承認待ちがあるあいだは 006 の方針で接続が保たれ、ボタンが効く
   - 承認の解決: その承認の通知を消す（つながなくてよい）
   - 自動化の失敗: `cron.runs` で最後の実行を取り、`showAutomationFailure`
4. つながらなければ、題だけの通知を出す（FR-022）。押すとアプリが開く

**改訂（2026-12-06、R13）**: 本文が載っていて解けたときは、上の 2・3 を飛ばし、つながずにすぐ 006 と同じ形の通知を出す（応答は `showReply`、承認は `showApproval`、自動化は `showAutomationFailure`）。
承認待ちは、通知を出したあと承認の一覧に入れ、006 の方針で接続を保ってボタンが効くようにする（つなげなければ、押したときに理由を示す）。
本文が無い・解けないときだけ、上の 2〜4 の道を通る
5. 借りを返す。ほかの条件が無ければ、006 の方針どおり接続を休む

`onMessageReceived` は受けてから約 20 秒で打ち切られうるので、全体を 15 秒で区切る。

## R10. 二重に出さない

**Decision**: 通知の id を 006 と同じにする（応答は `replyId(sessionKey)`、承認は `approvalId(key)`、自動化は `jobId`）。
同じ id で出せば書き換わるだけで、並ばない。
応答は 006 の `notified`（会話ごとに最後に通知した応答の id）で、同じ応答を 2 回出さない。送り手の `replyId` はアプリの `ChatMessage.id` と同じ作り方（`__openclaw.id`、無ければ `i<添字>-<時刻>`。どちらも `chat.history` の `limit: 6`）。
確かめて・出して・印を付けるまでを 1 つの鍵（`Mutex`）で囲み、印は表示し終えてから付ける（FCM で起きたプロセスが表示の前に止められても、次に出せるように）。
自動化の失敗は、送り手が本文に入れる実行の時刻（`runAt`）で 006 と同じ印（`jobId:runAt`）にする（2026-12-06 改訂。CJ レビュー）

## R11. 上書きの入れ替えと署名

**Decision**: 同じ ID・同じ署名で入れ替える（spec FR-003）。Play のアプリ署名鍵と手元の鍵（`SUMAHOCLAW_STORE_FILE`）が同じかは、作業の前にマスターが
Play Console（アプリの完全性 → アプリ署名）で確かめる。違うときは、Play から入れたストア版と手元の `push` 版は上書きできない（アンインストールが要る）。
手元で作った `store` 版と `push` 版どうしは、いつでも上書きできる。

## R12. ストア版に混ざっていないことの確かめ

**Decision**: `scripts/release.sh` に 2 つの確かめを足す（SC-004）。

- `./gradlew :app:dependencies --configuration storeReleaseRuntimeClasspath` に `com.google.firebase` が無い
- できた AAB の dex（`unzip -p "$AAB" 'base/dex/*'`）に `com/google/firebase` が無く、資源（`base/resources.pb`）に `google_app_id` が無い。どちらかを見つけたら止める

## R13. 本文の暗号化（2026-12-06 追加。マスター指定）

**Decision**: AES-256-GCM の共通鍵。端末が作り（`SecureRandom` の 32 バイト）、006 の接続情報と同じ暗号化した保存先に置き、`/register` の本文で送り手に渡す。
送り手は端末の宛先と一緒に保ち（権限 600）、本文の JSON を UTF-8 にして暗号化し、`nonce（12 バイト）‖ 暗号文 ‖ tag（16 バイト）` を base64url にして `data.body` に入れる。
追加の認証データ（AAD）に `sumahoclaw-push-v1|kind|at|ref`（ref は出来事の識別）を入れ、平文の部分と本文の組み替えを防ぐ。

- 端末は `javax.crypto`（`AES/GCM/NoPadding`）、送り手は `node:crypto`（`aes-256-gcm`）。どちらも標準の機能で、依存を足さない
- 鍵を渡す道は tailnet の中の HTTPS（Tailscale serve）。登録は機器の鍵の署名で確かめる（R7）。署名する文に鍵の SHA-256 を含め、途中で差し替えられないようにする
- 公開鍵の方式（端末が X25519 の公開鍵を渡す）も考えたが、送り手のマシンが乗っ取られれば Gateway そのものが読まれるので、共通鍵を送り手に置いても守りは変わらない。単純な方を取る
- 鍵は接続情報を消したら消して作り直す。宛先が変わっても鍵は同じでよい

**本文に入れるもの**（JSON。contracts/fcm-message.md）

| kind | 本文 |
|---|---|
| `reply` | エージェント名・会話名・応答の冒頭（006 と同じ選び方と文の作り方。300 文字） |
| `approval` | エージェント名・会話名・内容（コマンドまたは題）・対象・警告・選べる決定・期限 |
| `automation-failure` | 自動化の名前・エラーの 1 行目 |

送り手は応答の完了で `chat.history`（`limit: 4`）を読み、006 の `replyToNotify` と `plainText` を Node に写したもので冒頭を作る。
エージェント名は `agents.list`、会話名は `sessions.changed` の行から取る（どちらも `operator.read` で読める）。

**大きさ**: FCM の `data` は全体で 4,096 バイトまで。平文の項目と base64 の増え方（4/3）を引き、本文の JSON は 2,800 バイトまでにする。
承認の内容が収まらなければ、送り手が文字の境で切って末尾に「…」を付け、`truncated: true` を立てる。端末は 006 と同じく「続きはアプリで」を示す。

## 要承認の依存

| 依存 | 入る種類 | 理由 |
|---|---|---|
| `com.google.firebase:firebase-bom` ＋ `firebase-messaging` | `push` だけ | FCM の受け取り |
| `com.google.gms.google-services`（Gradle プラグイン） | ビルド時だけ | Firebase の設定ファイルを読む（R1） |
| `androidx.fragment:fragment`（1.9.1） | `push` だけ | Firebase（Play 開発者サービス）が引き込む 1.1.0 を引き上げる。1.1.0 のままだと Release の lint（`InvalidFragmentVersionForActivityResult`）で止まる（2026-12-06） |
