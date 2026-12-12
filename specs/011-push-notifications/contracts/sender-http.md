# Contract: 送り手の HTTP の受け口（アプリ → 送り手）

送り手は既定で `127.0.0.1:18791` で待ち、Tailscale の serve で `https://<Gateway のマシン>:18791/` に出す（research R8）。
本文は JSON（UTF-8）。応答も JSON。アプリは証明書を検証する HTTPS だけを使い、転送は追わない。
送り手の URL は既定ポートや末尾の `/` の表記をそろえて比較する。同じ送り手への登録・解除は直列に行い、解除を再試行する直前にまだ解除対象かを確かめる。

## POST /register

端末の宛先を登録・更新する。同じ `deviceId` の古い宛先は置き換える。

```json
{
  "v": 1,
  "deviceId": "<Gateway への接続に使う機器の id（公開鍵の SHA-256 の 16 進）>",
  "publicKey": "<Ed25519 の公開鍵、生の 32 バイトの base64url>",
  "fcmToken": "<FCM の宛先>",
  "label": "Pixel 11 Pro",
  "contentKey": "<本文の鍵。AES-256 の 32 バイトの base64url（research R13）>",
  "signedAt": 1796513583849,
  "signature": "<下の文を機器の鍵で署名した base64url>"
}
```

署名する文（`|` でつなぐ。Gateway の v3 と同じ書き方）:

```text
sumahoclaw-push-v1|register|<deviceId>|<fcmToken>|<sha256(contentKey) の 16 進>|<signedAt>
```

`contentKey` が無い要求（`unregister`・`test`）では 5 つ目を空にする。`fcmToken` が無ければ 4 つ目を空にする。

送り手が確かめること（どれかが外れたら 403。理由の文は返さず `{"ok":false,"error":"forbidden"}`）:

1. `sha256(publicKey) == deviceId`
2. 署名が正しい
3. `|now - signedAt| <= 5 分`
4. その `deviceId` が設定の `allowedDevices` にある（`unregister` は除く。書いていなければ誰も登録できない。2026-12-06。CJ レビュー）
5. `system-presence` に、その `deviceId` で `operator` の役割の行がある（送り手が Gateway につながっていなければ 503 `{"ok":false,"error":"gateway-unavailable"}`）。`unregister` は除く（機器の id は公開鍵の SHA-256 なので、署名だけで本人と分かる。別の Gateway に移った・Gateway が止まった端末からも外せるように。2026-12-11 コードレビュー）

成功: `200 {"ok": true}`

## POST /unregister

本文は `/register` と同じで、署名する文の `register` を `unregister` にする（`fcmToken` は空でもよい）。その `deviceId` の宛先を消す。
「通知設定」をオフにしたとき・接続情報を消したときにアプリが呼ぶ。

## GET /status

認証なし。秘密を含まない。

```json
{ "ok": true, "version": "1.0.0", "gateway": "connected | connecting | paired-wait | error", "lastEventAt": 1796513583849, "devices": 1 }
```

アプリの通知の設定に「送り手: つながっている・最後の出来事 3 分前」として示す（spec FR-025）。

## POST /test

本文・確かめは `/register` と同じ（文の `register` を `test` に）。その `deviceId` の宛先に `kind = test` を送る。
アプリの通知の設定の「即時通知のテスト」が呼ぶ。

## 制限

- 本文は 8 KiB まで
- 同じ `deviceId` からの要求は 1 分に 10 回まで（超えたら 429）
- 送り手はログに `fcmToken`・`contentKey`・署名・公開鍵を出さない（`deviceId` の先頭 8 文字だけ）
