# Quickstart: 自分用ビルドの即時通知（FCM）

## 0. 始める前に（1 回だけ・マスター）

1. Play Console の「アプリの完全性 → アプリ署名」で、アプリ署名鍵とアップロード鍵の証明書が同じかを見る（research R11）。違えば、Play のストア版と自分用ビルドの上書きはできない
2. Firebase プロジェクトを作り、Android アプリを 2 つ登録する（`jp.miyavi.android.sumahoclaw` と `jp.miyavi.android.sumahoclaw.debug`）
3. `google-services.json` を落として `app/src/push/google-services.json` に置く（`.gitignore` 済み）
4. 「プロジェクトの設定 → サービス アカウント」で鍵を作り、Gateway のマシンの `~/.config/sumahoclaw-push/fcm-service-account.json` に置く（権限 600）

## 1. 自分用ビルドを入れる

```sh
./gradlew installPushDebug      # 開発版（別のアプリとして入る）
./gradlew installPushRelease    # Release 版（ストア版を上書き）
```

ストア版に戻すときは `./gradlew installStoreRelease`。

## 2. 送り手を動かす（Gateway のマシン）

```sh
mkdir -p ~/.config/sumahoclaw-push && chmod 700 ~/.config/sumahoclaw-push
cat > ~/.config/sumahoclaw-push/config.json   # data-model の設定（gatewayToken は初回だけ）
chmod 600 ~/.config/sumahoclaw-push/config.json
node push-sender/sender.mjs --check           # 設定と FCM の鍵を確かめ、Gateway へ 1 回つないで終わる
cp push-sender/sumahoclaw-push.service ~/.config/systemd/user/
systemctl --user daemon-reload && systemctl --user enable --now sumahoclaw-push
tailscale serve --bg --https=18791 http://127.0.0.1:18791   # 既存の serve（443・18790・39333）は触らない
```

初回は Gateway が送り手の機器の承認を求めることがある（ループバックなら自動のことが多い）。求められたら Control UI で承認する。

## 3. 確かめる

### 単体テスト

```sh
./gradlew testStoreDebugUnitTest testPushDebugUnitTest --tests '*core.push*'
node --test push-sender/test/
```

### ストア版に混ざっていない（SC-004）

```sh
./gradlew :app:dependencies --configuration storeReleaseRuntimeClasspath | grep -c firebase   # 0
```

### 実機

| # | 手順 | 期待 | 対応 |
|---|---|---|---|
| 1 | 自分用ビルドで通知の設定を開く | 「即時通知: 登録済み」と送り手の状態 | FR-020・025 |
| 2 | 即時通知のテスト | 数秒で通知 | FR-011 |
| 3 | 常時接続オフ、アプリを閉じて 1 分待ち、依頼の応答を完了させる | 5 秒以内に 006 と同じ応答の通知 | US1・SC-001 |
| 4 | その会話を開いたまま応答 | 通知が出ない | US1-2 |
| 5 | 常時接続オンで応答 | 通知は 1 つだけ | US1-4・FR-023 |
| 6 | 常時接続オフで閉じ、承認が要るコマンド | 全文の承認の通知。ボタンで許可 → 作業が続く | US2 |
| 7 | 6 の通知を PC で承認 | 通知が消える | US2-3 |
| 8 | 失敗する自動化を実行 | 失敗の通知 | US3 |
| 9 | 機内モードで 3 の出来事 → 戻す | FCM が後から届き、本文入りの通知 | FR-021 |
| 9b | Tailscale を切ったまま 3 の出来事 | 本文入りの通知が出る（Gateway につながなくても） | FR-021 |
| 9c | 送り手の状態ファイルの鍵を書き換えて 3 の出来事 | Gateway から取った通知、つなげなければ題だけ | FR-022 |
| 10 | ストア版 → 自分用 → ストア版を上書きで 3 往復 | 設定・接続先が残る | SC-005 |
| 11 | ストア版を入れたまま応答 | 何も出ない。送り手のログにエラーが溜まらない | Edge |
| 12 | 送り手を止める | 通知の設定に「送り手に届かない」 | FR-025 |
| 13 | 常時接続オフで 24 時間待ち受け | 応答・承認の 99% 以上が通知。電池 1 時間 0.5% 以下 | SC-002・003 |
