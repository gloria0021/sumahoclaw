# SumahoClaw

[English](README.md) | 日本語

[OpenClaw](https://github.com/openclaw/openclaw)の非公式Androidクライアントです。OpenClawでのスマホAIコーディングを快適にするために作りました。ファイルツリー、ファイルビューワー、ターミナル、並行開発(WorkTree)のしやすさを意識しています。
> OpenClawの全機能を網羅することは目指していません

https://github.com/user-attachments/assets/460b1cbb-cf53-4374-a51c-96633a2e692d

## 対応バージョン

- OpenClaw Gateway: 2026.11.10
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
- モデル・エフォートを切り替え、使用量やホストのメモリ・ディスクも確認できます。使用枠は ChatGPT・Claude・Antigravity に対応しています。
- 古いメッセージを遡って読め、会話の中をキーワードで検索できます。
- エージェントのメッセージに ✅・⏳ のリアクションを付けられます。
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

## 即時通知（自分でビルドする版）

Play ストアと GitHub Release の版（flavor `store`）には Firebase のコードが入っていません。通知は Gateway との常時接続で受け取ります。

常時接続なしで Firebase Cloud Messaging から即時に通知を受け取りたい場合は、`push` の版を自分でビルドします。

1. Firebase プロジェクトを作り、Android アプリ `jp.miyavi.android.sumahoclaw`（開発版も使うなら `jp.miyavi.android.sumahoclaw.debug`）を登録します。
2. `google-services.json` を落とし、`app/src/push/google-services.json` に置きます（Git には入りません）。
3. ビルドして入れます: `./gradlew installPushRelease`（または `installPushDebug`）。アプリの ID は `store` の版と同じなので、同じ鍵で署名していれば上書きで入れ替わります。
4. Gateway のマシンで送り手を動かします: [`push-sender/README.md`](push-sender/README.md)。Gateway に operator としてつなぐだけで OpenClaw の改造は要らず、通知の本文は端末ごとの鍵で暗号化するので Google からは読めません。

設計: [`specs/011-push-notifications/`](specs/011-push-notifications/spec.md)

## プライバシーポリシー

[プライバシーポリシー](docs/privacy-policy.md)（日本語 / English）

## ライセンス

[MIT License](LICENSE)

同梱しているライブラリ・フォント・アイコンの許諾は、アプリの「設定 → 情報 → オープンソースのライセンス」で読めます。`reference/openclaw/` は [OpenClaw](https://github.com/openclaw/openclaw)（MIT License）のソースと資料の写しで、OpenClaw の許諾（`reference/openclaw/LICENSE`）に従います。
