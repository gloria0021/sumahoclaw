# SumahoClaw push sender

SumahoClaw の自分用ビルド（flavor `push`）に、OpenClaw Gateway の出来事（応答の完了・自動化の実行の終わり・承認待ち）を FCM で即時に届ける送り手です。自動化の実行の終わりは判定せずに全部送り、通知にするか（会話に結果が届いたものだけ）はアプリが決めます。
仕様は [`specs/011-push-notifications/`](../specs/011-push-notifications/spec.md)。

- OpenClaw には手を入れません。Gateway に operator（読み取りと承認の出来事だけ）として WebSocket でつなぎ、公開のプロトコルだけを使います
- 通知の本文は、端末が作った鍵（AES-256-GCM）で暗号化して FCM に載せます。Google からは読めません
- 依存はありません（Node.js 22 以上の組み込みの機能だけ）

## 用意するもの

1. Firebase プロジェクト。Android アプリ `jp.miyavi.android.sumahoclaw`（と開発版 `jp.miyavi.android.sumahoclaw.debug`）を登録し、
   `google-services.json` をアプリの `app/src/push/` に置いてビルドします（`./gradlew installPushRelease`）
2. Firebase の「プロジェクトの設定 → サービス アカウント」で作った鍵（JSON）。Gateway のマシンに置きます

## 設定

`~/.config/sumahoclaw-push/config.json`（フォルダは 700、ファイルは 600）:

```json
{
  "gatewayUrl": "ws://127.0.0.1:18789",
  "gatewayToken": "<Gateway のトークン。初回の接続にだけ使う>",
  "serviceAccountFile": "~/.config/sumahoclaw-push/fcm-service-account.json",
  "listen": "127.0.0.1:18791",
  "allowedDevices": ["<通知を届けてよい端末の機器の id（64 桁の 16 進）>"]
}
```

`allowedDevices` に無い端末は登録できません（本文に会話と承認の中身が入るため。権限を絞った operator の端末に届けない）。
初めて登録しようとした端末は、送り手の記録（`journalctl --user -u sumahoclaw-push`）に `add "<id>" to the config` と出るので、その id を足して送り手を再起動します。
外した端末は、次の起動で登録からも除かれます。

状態（送り手の機器の鍵・登録された端末）は `~/.local/state/sumahoclaw-push/` に置かれます。

```sh
node push-sender/sender.mjs --check   # 設定と鍵を確かめ、Gateway へ 1 回つないで終わる
```

初回は Gateway が送り手の機器の承認を求めることがあります（ループバックからの接続は自動で承認されることが多い）。
求められたら Control UI の機器の一覧で承認します。

## 常駐させる

```sh
cp push-sender/sumahoclaw-push.service ~/.config/systemd/user/
# ExecStart の node のパスとリポジトリの場所を自分の環境に合わせる（nvm の node は systemd から見えないことがある）
systemctl --user daemon-reload && systemctl --user enable --now sumahoclaw-push
journalctl --user -u sumahoclaw-push -f
```

## アプリから届くようにする

アプリは既定で「Gateway と同じ名前の 18791 番（`https://<Gateway のマシン>:18791/`）」に登録します。Tailscale の serve で、送り手をその番号に出します
（tailnet の外には出しません。443 番は Gateway 側の serve が使っているので触りません）:

```sh
tailscale serve --bg --https=18791 http://127.0.0.1:18791
```

アプリの「設定 → 通知」の「通知設定」がオンなら、Gateway につながったときに自動で登録されます。同じ画面の即時通知の行から、テストの通知を送れます。

## 受け口

| 道 | 用途 |
|---|---|
| `GET /status` | 状態（秘密を含まない） |
| `POST /register` | 端末の宛先と本文の鍵の登録（機器の鍵の署名と、Gateway につながっている機器かを確かめる） |
| `POST /unregister` | 登録を外す |
| `POST /test` | テストの通知 |

詳細は [`contracts/sender-http.md`](../specs/011-push-notifications/contracts/sender-http.md)。

## テスト

```sh
node --test push-sender/test/*.test.mjs
```
