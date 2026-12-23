# SumahoClaw

[English](README.md) | 日本語

[OpenClaw](https://github.com/openclaw/openclaw)の非公式Androidクライアントです。OpenClawでのスマホAIコーディングを快適にするために作りました。ファイルツリー、ファイルビューワー、ターミナル、並行開発(WorkTree)のしやすさを意識しています。
> OpenClawの全機能を網羅することは目指していません

https://github.com/user-attachments/assets/460b1cbb-cf53-4374-a51c-96633a2e692d

## 対応バージョン

- OpenClaw Gateway: 2026.12.10 を推奨（この版で動作を確かめています）。それより古い Gateway でも基本の機能は使えるように作っていますが、0.7.0 では確かめていません。古い Gateway に無い機能（リアクションなど）は表示されません
- Android 13 以上

## 特徴

Material3 Expressiveデザインのネイティブアプリです。

### テーマ

| テーマ名 | ライト | ダーク |
| --- | --- | --- |
| OpenClaw | <img src="docs/media/theme-openclaw-light.png" width="220" alt="OpenClaw — light"> | <img src="docs/media/theme-openclaw-dark.png" width="220" alt="OpenClaw — dark"> |
| Monochrome | <img src="docs/media/theme-monochrome-light.png" width="220" alt="Monochrome — light"> | <img src="docs/media/theme-monochrome-dark.png" width="220" alt="Monochrome — dark"> |
| Dynamic(Wallpaper) | <img src="docs/media/theme-dynamic-light.png" width="220" alt="Dynamic Color — light"> | <img src="docs/media/theme-dynamic-dark.png" width="220" alt="Dynamic Color — dark"> |
| カスタム | <img src="docs/media/theme-custom-light.png" width="220" alt="カスタム — light"> | <img src="docs/media/theme-custom-dark.png" width="220" alt="カスタム — dark"> |

### 接続

Gateway接続はURLとトークンをいれてApprove。
Tailscale推奨です。

<p>
  <img src="docs/media/gateway-connection.png" width="220" alt="Gateway 接続画面">
</p>

### サイドパネル

- チャットモードと開発モードを長押しで切り替えられます。
- 開発モードでは Git の差分・ブランチ・ワークツリーを確認できます。
- 最大4体のエージェントをタブですばやく切り替えられます。
- 会話をキーワードで横断検索できます。
- （実験機能）上部を[バーチャルオフィス](#バーチャルオフィス実験機能)にできます。

<p>
  <img src="docs/media/side-panel-chat.png" width="220" alt="チャット一覧">
  <img src="docs/media/side-panel-dev.png" width="220" alt="プロジェクト別の開発一覧">
  <img src="docs/media/side-panel-agent-settings.png" width="220" alt="表示するエージェントの設定">
</p>

### セッション画面

- セッションの会話を表示しメニューから各機能へアクセスできます。
- モデル・エフォートを切り替え、使用量やホストのメモリ・ディスクも確認できます。モデルはプロバイダ別に並びます。ChatGPT・Claude・Antigravity の使用枠はサイドパネルとセッションのシートの両方で確認できます。
- 古いメッセージを遡って読め、会話の中をキーワードで検索できます。
- エージェントの発言に返信したり、✅・⏳ のリアクションを付けたりできます。返信先を押すと元の発言に戻れます。
- 5 MB 以下の PDF・HTML 添付は会話内でプレビューでき、押すと全画面で拡大して読めます。
- ほかの会話や自動化から届いたメッセージは、送り元の顔と名前付きで表示します。
- 作業フォルダの Git の履歴をグラフ付きで確認できます。

<p>
  <img src="docs/media/session-menu.png" width="220" alt="会話のメニュー">
  <img src="docs/media/session-model-usage.png" width="220" alt="モデル・使用量・ホストのリソース">
</p>

### バーチャルオフィス（実験機能）

- サイドパネルのエージェント（最大4体）がキャラクターとして登場。見た目は人・犬・猫・ユニークの20種類から選べます。
- セッションが動いている間は自分のデスクで作業し、未読があればメールを読んだり休憩したりします。
- 光は1日の時刻で移り変わります。
- OpenClaw の Control UI のプラグイン（`office-plugin/`）で、Web でも大きく表示できます。1日の動きを早送りの動画にもできます。
- キャラクターをタップすると、その人に寄って見られます。

<p>
  <img src="docs/media/virtual-office-day.png" width="220" alt="昼のバーチャルオフィス。2体がデスクで作業し、2体が談笑している">
  <img src="docs/media/virtual-office-night.png" width="220" alt="夜のバーチャルオフィス。1体がデスクで作業し、2体が仮眠室で寝ている">
</p>

### ファイル・ターミナル・並行開発

- ファイルツリーで日付・サイズを確認し、アップロードやファイル・フォルダの作成ができます。
- ファイルビューアーでファイルを表示・編集・削除できます。
- ターミナルを利用できます。出力の URL を押すとスマホのブラウザで開き、ログインのコードは帯で知らせます。
- 設定から Claude にログインできます。
- 並行開発ボタンからワークツリーをすばやく作成できます。
- 並行開発を終えるときは、マージを依頼するかボツにするかを選べます。

<p>
  <img src="docs/media/file-tree-menu.png" width="220" alt="ファイルツリーと操作メニュー">
  <img src="docs/media/file-editor.png" width="220" alt="ファイルの表示・編集">
  <img src="docs/media/terminal.png" width="220" alt="ターミナル">
  <img src="docs/media/parallel-work-create.png" width="220" alt="並行開発用のワークツリー作成">
  <img src="docs/media/parallel-work-finish.png" width="220" alt="並行開発を終える（マージを依頼・ボツ）">
</p>

### エージェント設定

エージェントの概要、性格、スキルを確認できます。

<p>
  <img src="docs/media/agent-overview.png" width="220" alt="エージェントの概要">
  <img src="docs/media/agent-persona.png" width="220" alt="性格を定義するファイル">
  <img src="docs/media/agent-skills.png" width="220" alt="スキルの管理">
</p>

### 自動化

自動化の確認・変更・実行ができます。スケジュールは頻度と時刻を選んで組み立てられます。

<p>
  <img src="docs/media/automation-list.png" width="220" alt="自動化の一覧">
  <img src="docs/media/automation-details.png" width="220" alt="自動化の詳細と実行設定">
</p>

### ホーム画面のショートカット

エージェントやセッションを開くショートカットを作成・編集しホーム画面からすばやくアクセスできます。

<p>
  <img src="docs/media/launcher-shortcuts.png" width="220" alt="ホーム画面から開くショートカット">
  <img src="docs/media/launcher-shortcut-editor.png" width="220" alt="ショートカットの編集">
</p>

## Claws Office（OpenClaw の Control UI のプラグイン）
https://github.com/user-attachments/assets/f14a659f-097e-4222-b9a5-7e4325429849


アプリのバーチャルオフィスを、OpenClaw の Control UI（Web）に「オフィス」のページとして大きく表示するプラグインです（[`office-plugin/`](office-plugin/README.md)）。部屋・キャラクター・動きはアプリと同じものを使います。

- エージェントが会話や自動化で動いている間は自分のデスクで作業し、未読があればメールを読んだり休憩したりします。光は 1 日の時刻で移り変わります。
- 上の帯に、誰がどのセッション・ジョブで動いたかをコンソールのようなログで表示します。右の列にはエージェントの顔と説明が並びます。
- 右上の設定から、表示するエージェント（4 体まで）・並び・キャラクターを選べます。選んだ内容は Gateway に保存され、SumahoClaw のアプリのサイドパネルのタブとオフィスにも反映されます。
- 「行動記録」で日付と時間帯を選ぶと、その間のエージェントの動きを Gateway の記録から作り直し、720 倍の早送りでプレビューしたり 1920×1080 の MP4 動画に書き出したりできます。記録から読むのは会話・ジョブの名前と時刻だけで、会話の中身は読みません（動画を公開するときは、会話の名前に見せたくない語が入っていないか確かめてください）。

### インストール

必要なもの: OpenClaw Gateway 2026.12.4 以上（Gateway のマシンに `openclaw` コマンド）、Node.js 22 以上と npm。

Gateway のマシンで:

```bash
git clone https://github.com/gloria0021/sumahoclaw.git
cd sumahoclaw/office-plugin
npm install
npm run build
openclaw plugins install "$PWD" --force
```

入ったら Control UI のサイドバーの「…」から「オフィス」を開きます（住所は `/plugin?plugin=claws-office&id=office`）。開かないときは、設定 → プラグイン → 詳細 →「プラグイン UI を再読み込み」を試してください。

更新するときは `git pull` のあと、`npm install`・`npm run build`・`openclaw plugins install "$PWD" --force` をもう一度実行します。プラグインの API は OpenClaw の側でまだ実験的な扱いのため、OpenClaw を更新したらページが開くかを確かめてください。プラグインが無い Gateway でも、アプリのバーチャルオフィスは今までどおり端末だけで動きます。

## 即時通知（自分で設定する版）

Play ストアと GitHub Release の版（flavor `store`）には Firebase のコードが入っていません。通知は Gateway との常時接続で受け取ります。

常時接続なしで Firebase Cloud Messaging（FCM）から即時に通知（応答の完了・承認待ち・自動化）を受け取りたい場合は、`push` の版を自分でビルドし、Gateway のマシンで「送り手」（[`push-sender/`](push-sender/README.md)）を動かします。OpenClaw の改造は要りません。送り手は Gateway に operator としてつなぎ、通知の本文は端末ごとの鍵で暗号化して送るので、Google からは読めません。

### 1. Firebase を用意する

1. [Firebase コンソール](https://console.firebase.google.com/)でプロジェクトを作り、Android アプリ `jp.miyavi.android.sumahoclaw` を登録します（開発版も使うなら `jp.miyavi.android.sumahoclaw.debug` も）。
2. `google-services.json` を落として、`app/src/push/google-services.json` に置きます（Git には入りません）。
3. 「プロジェクトの設定 → サービス アカウント」で秘密鍵（JSON）を作り、Gateway のマシンの `~/.config/sumahoclaw-push/fcm-service-account.json` に置きます（権限 600）。

### 2. アプリをビルドして入れる

```bash
./gradlew installPushDebug     # 開発版（別のアプリとして入る。署名の用意は要らない）
./gradlew installPushRelease   # Release 版（署名の鍵が要る）
```

Release 版は `~/.gradle/gradle.properties` の `SUMAHOCLAW_STORE_FILE`・`SUMAHOCLAW_STORE_PASSWORD`・`SUMAHOCLAW_KEY_ALIAS`・`SUMAHOCLAW_KEY_PASSWORD` で自分の鍵を指定します。アプリの ID はストア版と同じなので、Play ストアや GitHub Release の版を入れている場合は、署名が違うため一度アンインストールしてから入れてください。

### 3. 送り手を動かす（Gateway のマシン）

Node.js 22 以上で動きます（依存はありません）。`~/.config/sumahoclaw-push/config.json` を作ります（フォルダは 700、ファイルは 600）:

```json
{
  "gatewayUrl": "ws://127.0.0.1:18789",
  "gatewayToken": "<Gateway のトークン。初回の接続にだけ使う>",
  "serviceAccountFile": "~/.config/sumahoclaw-push/fcm-service-account.json",
  "listen": "127.0.0.1:18791",
  "allowedDevices": []
}
```

```bash
node push-sender/sender.mjs --check    # 設定と鍵を確かめ、Gateway へ 1 回つないで終わる
cp push-sender/sumahoclaw-push.service ~/.config/systemd/user/
# ExecStart の node のパスとリポジトリの場所を自分の環境に合わせる
systemctl --user daemon-reload && systemctl --user enable --now sumahoclaw-push
```

初回は Gateway が送り手の機器の承認を求めることがあります。求められたら Control UI の機器の一覧で承認してください。

### 4. プッシュ通知を有効化

アプリは「Gateway と同じ名前の 18791 番」（`https://<Gateway のマシン>:18791/`）に登録します。Tailscale を使っているなら、送り手を tailnet の中だけに出します:

```bash
tailscale serve --bg --https=18791 http://127.0.0.1:18791
```

本文の鍵を守るため、アプリは証明書を確かめられる https の送り手にしか登録しません（`http://` では登録せず、設定の画面に理由を出します）。Gateway に `ws://` でつないでいる場合も、送り手は https で出してください。

アプリの設定で「通知設定」をオンにすると、Gateway につながったときに登録を試みます。初めての端末は送り手に断られ、送り手の記録（`journalctl --user -u sumahoclaw-push`）に `add "<id>" to the config` と出ます。その id を `allowedDevices` に足して送り手を再起動し、同じ画面の即時通知の行から登録し直してください。同じ行からテストの通知を送れます。

詳しくは [`push-sender/README.md`](push-sender/README.md)、設計は [`specs/011-push-notifications/`](specs/011-push-notifications/spec.md) にあります。

## プライバシーポリシー

[プライバシーポリシー](docs/privacy-policy.md)（日本語 / English）

## ライセンス

[MIT License](LICENSE)

同梱しているライブラリ・フォント・アイコンの許諾は、アプリの「設定 → 情報 → オープンソースのライセンス」で読めます。`reference/openclaw/` は [OpenClaw](https://github.com/openclaw/openclaw)（MIT License）のソースと資料の写しで、OpenClaw の許諾（`reference/openclaw/LICENSE`）に従います。
