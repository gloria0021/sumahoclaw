# Contract: FCM のメッセージ（送り手 → 端末）

データだけのメッセージ。値はすべて文字列（FCM の `data` の決まり）。本文（応答の文・コマンド・エラーの文）は `body` に暗号化して載せ、平文では載せない（research R13）。

```json
{
  "message": {
    "token": "<端末の宛先>",
    "data": {
      "v": "1",
      "kind": "reply | approval | approval-resolved | test",
      "at": "1796513583849",
      "agentId": "architect",
      "sessionKey": "agent:architect:main",
      "approvalKind": "exec | plugin | system-agent",
      "approvalId": "…",
      "automation": "1",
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
| `reply` | `sessionKey` | `agentId`・`automation`（会話に届いた自動化の結果なら `1`） | 3600s | `reply:<sessionKey>` |
| `automation` | `jobId`・`delivered`（Gateway が結果を届けたら `1`、それ以外 `0`） | `runAt`（実行の始まり）・`agentId`・`sessionKey`（届け先の会話にその回の結果があるとき。`body` も付く） | 3600s | `automation:<jobId>:<runAt>` |
| `approval` | `approvalKind`・`approvalId` | `agentId`・`sessionKey` | 承認の期限まで（最低 60s） | `approval:<approvalKind>:<approvalId>` |
| `approval-resolved` | `approvalKind`・`approvalId` | | 600s | `approval:<approvalKind>:<approvalId>` |
| `test` | | | 60s | `test` |

- `body` の AAD は `sumahoclaw-push-v1|<kind>|<at>|<ref>`（UTF-8）。`ref` は会話の key（`reply`）、`<approvalKind>:<approvalId>`（`approval`）、`<jobId>:<runAt>`（`automation`）。`approval-resolved` と `test` には `body` を付けない
- `v` が知らない値なら、端末は題だけの通知を出す（送り手が先に新しくなっても、黙って捨てない）
- `kind` が知らない値なら、端末は何もしない（2026-12-13 にやめた `automation-failure` も。会話に出ないものは通知しない）
- `approvalKind` の `system-agent` は OpenClaw の設定変更（2026-12-24）。`approvalId` は `system-agent:<uuid>` の形でコロンを含む。知らない `approvalKind` の知らせは、端末は何もしない（送り手だけ新しいとき、古いアプリには何も出ない）
- `reply` は応答の完了だけ。自動化の会話（作業用）の実行の完了は送らない。最後の応答が会話に届いた自動化の結果なら `automation: "1"` を付け、端末は `automation` で通知の種類（応答の完了・自動化）を選ぶ
- `automation` は自動化の実行の終わり（Gateway の `cron` の `finished`）ごとに、判定せずに全部送る。出すかどうかは端末が決める（`delivered` が `1` で `sessionKey` があるものだけ出す。006 FR-021）。`sessionKey` があるものは高優先度、無いもの（報告なし・失敗・届け方 none・外のチャンネルだけ）は通常の優先度で送る（高優先度で受けて通知を出さないことが続くと、端末がアプリの高優先度を後回しにするため）。本文は `reply` と同じ形（2026-12-15。Gateway は結果を届け先の会話に書き込んでもその会話の `sessions.changed` を出さないため、会話の変化からは見つけられない）
- `at` は送り手が出来事を受けた時刻（ミリ秒）。端末は 1 日より古いものを捨てる

## 本文（`body` を解いた JSON）

```json
{ "agentName": "キノ", "sessionTitle": "毎朝のスケジュール", "text": "今日の予定は…" }
```

| kind | 項目 |
|---|---|
| `reply` | `agentName`・`sessionTitle`・`text`（300 文字まで）・`replyId`（履歴の id。006 の通知済みの印に使う）・`image`（文が無く画像だけのとき true） |
| `approval` | `agentName`・`sessionTitle`・`detail`（コマンド・プラグインの題・設定変更の中身）・`target`（文字列の配列）・`warning`・`decisions`（`once`・`always`・`deny` の配列）・`expiresAtMs`・`truncated` |

本文の JSON は UTF-8 で 2,800 バイトまで（research R13）。

## 端末の動き（R9。本文を解けたときは R13 の改訂）

| kind | 本文を解けたとき | 解けず、つながったとき | 解けず、つながらないとき |
|---|---|---|---|
| `reply` | つながずに 006 と同じ応答の通知（開いている会話・その種類の通知がオフなら出さない） | 006 と同じ応答の通知（開いている会話・その種類の通知がオフなら出さない） | 題だけ「応答が届きました」 |
| `approval` | つながずに 006 と同じ承認の通知（ボタン付き）。承認の一覧に入れて接続を保つ | 承認の一覧を取り直し、006 と同じ承認の通知 | 題だけ「承認を待っています」。押すと承認の画面 |
| `approval-resolved` | その承認の通知を消す（つながなくてよい） | 同じ | 同じ |
| `test` | 006 のテスト通知と同じ形（題は「即時通知のテスト」） | 同じ | 同じ |
