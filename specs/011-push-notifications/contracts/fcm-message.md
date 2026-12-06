# Contract: FCM のメッセージ（送り手 → 端末）

データだけのメッセージ。値はすべて文字列（FCM の `data` の決まり）。本文（応答の文・コマンド・エラーの文）は `body` に暗号化して載せ、平文では載せない（research R13）。

```json
{
  "message": {
    "token": "<端末の宛先>",
    "data": {
      "v": "1",
      "kind": "reply | approval | approval-resolved | automation-failure | test",
      "at": "1796513583849",
      "agentId": "architect",
      "sessionKey": "agent:architect:main",
      "approvalKind": "exec | plugin",
      "approvalId": "…",
      "jobId": "…",
      "body": "<base64url( nonce 12B ‖ AES-256-GCM の暗号文 ‖ tag 16B )>"
    },
    "android": {
      "priority": "HIGH",
      "ttl": "3600s",
      "collapse_key": "<種類>:<識別子>"
    }
  }
}
```

| kind | 必ずある | あれば | ttl | collapse_key |
|---|---|---|---|---|---|
| `reply` | `sessionKey` | `agentId` | 3600s | `reply:<sessionKey>` |
| `approval` | `approvalKind`・`approvalId` | `agentId`・`sessionKey` | 承認の期限まで（最低 60s） | `approval:<approvalKind>:<approvalId>` |
| `approval-resolved` | `approvalKind`・`approvalId` | | 600s | `approval:<approvalKind>:<approvalId>` |
| `automation-failure` | `jobId` | `agentId` | 86400s | `cron:<jobId>` |
| `test` | | | 60s | `test` |

- `body` の AAD は `sumahoclaw-push-v1|<kind>|<at>|<ref>`（UTF-8）。`ref` は会話の key（`reply`）、`<approvalKind>:<approvalId>`（`approval`）、`jobId`（`automation-failure`）。`approval-resolved` と `test` には `body` を付けない
- `v` が知らない値なら、端末は題だけの通知を出す（送り手が先に新しくなっても、黙って捨てない）
- `kind` が知らない値なら、端末は何もしない
- `at` は送り手が出来事を受けた時刻（ミリ秒）。端末は 1 日より古いものを捨てる

## 本文（`body` を解いた JSON）

```json
{ "agentName": "キノ", "sessionTitle": "毎朝のスケジュール", "text": "今日の予定は…" }
```

| kind | 項目 |
|---|---|
| `reply` | `agentName`・`sessionTitle`・`text`（300 文字まで）・`replyId`（履歴の id。006 の通知済みの印に使う）・`image`（文が無く画像だけのとき true） |
| `approval` | `agentName`・`sessionTitle`・`detail`（コマンドまたは題）・`target`（文字列の配列）・`warning`・`decisions`（`once`・`always`・`deny` の配列）・`expiresAtMs`・`truncated` |
| `automation-failure` | `name`・`error`（1 行目。長ければ縮める）・`runAt`（実行の時刻。006 と同じ印に使う） |

本文の JSON は UTF-8 で 2,800 バイトまで（research R13）。

## 端末の動き（R9。本文を解けたときは R13 の改訂）

| kind | 本文を解けたとき | 解けず、つながったとき | 解けず、つながらないとき |
|---|---|---|---|
| `reply` | つながずに 006 と同じ応答の通知（開いている会話・応答の通知がオフなら出さない） | 006 と同じ応答の通知（開いている会話・応答の通知がオフなら出さない） | 題だけ「応答が届きました」 |
| `approval` | つながずに 006 と同じ承認の通知（ボタン付き）。承認の一覧に入れて接続を保つ | 承認の一覧を取り直し、006 と同じ承認の通知 | 題だけ「承認を待っています」。押すと承認の画面 |
| `approval-resolved` | その承認の通知を消す（つながなくてよい） | 同じ | 同じ |
| `automation-failure` | つながずに 006 と同じ失敗の通知 | 006 と同じ自動化の失敗の通知 | 題だけ「自動化が失敗しました」 |
| `test` | 006 のテスト通知と同じ形（題は「即時通知のテスト」） | 同じ | 同じ |
