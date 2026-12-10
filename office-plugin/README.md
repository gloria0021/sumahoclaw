# Claws Office（OpenClaw の Control UI のプラグイン）

SumahoClaw のバーチャルオフィス（spec 009）を、OpenClaw の Control UI に「オフィス」のページとして出す。部屋・人・動きはアプリと同じ `../app/src/main/assets/office/office.js` をビルドで取り込む（写しは作らない）。

## 作る・入れる

```bash
cd office-plugin
npm install
npm test          # 状態の作り方（office-state.ts）
npm run check     # 型（ブラウザ側）
npm run build     # dist/ と openclaw.plugin.json の controlUi を作り直す
npm run validate
openclaw plugins install "$PWD" --force   # Gateway に写して入れる（入れ直しも同じ）
```

入れたら Control UI のサイドバーの「…」から「オフィス」を開く（住所は `/plugin?plugin=claws-office&id=office`）。画面だけを直したときは、設定 → プラグイン → 詳細 →「プラグイン UI を再読み込み」。

## 見た目の確認（プレビュー）

見た目だけの直しは Gateway に入れる前にプレビューで見る（入れ直しに 1〜2 分かかるため）。

```bash
npm run preview   # ビルドして、tailnet のプレビューに書き出す
```

`http://server.tail705122.ts.net:8765/architect/claws-office/` で、ビルドした画面を仮の Control UI（`preview/harness.js`）に載せて見られる。オフィスとキャラクターの見本は本物、セッションは仮のデータ、エージェントの名前・説明・アバターは Gateway の agents.list から取る（アバターを含むのでリポジトリには入れない）。左の ◐ で Control UI のライト／ダーク（オフィスの光は右上の設定の「時間帯」）、▶ で誰かを動かす。

## OpenClaw を更新したら

プラグインの API は実験的な扱い（`docs/plugins/sdk-overview.md` の API stability）。OpenClaw に触れるのは `src/control-ui.ts` だけ。

1. `npm run validate` と `npm run build -- --check`（`openclaw plugins build --check`）が通るか
2. Control UI で「オフィス」が開き、動いているエージェントがデスクにいるか
3. 壊れていたら `src/control-ui.ts` を新しい API に合わせ、`package.json` の `openclaw.compat` と `build.openclawVersion` を確かめた版にする

## キャラクターと並びの共有

ページ右上の設定のアイコンから開く「メンバー」で、出すエージェント（4 体まで）・並び・キャラクターを変える。どれも Gateway に保存し（`src/index.ts`、keyed store の namespace `avatars`・`layout`）、SumahoClaw のアプリと共有する（アプリのサイドパネルのタブにも効く）。アプリは `plugins.sessionAction`（pluginId `claws-office`）で `avatars.*`・`layout.*`（get / set / seed）を呼び、プラグインが無ければ端末だけで動く。

```bash
openclaw gateway call plugins.sessionAction --params '{"pluginId":"claws-office","actionId":"avatars.get","payload":{}}' --json
```

## アクティビティ

オフィスは左下に約 0.9 で描き、上の帯にコンソールのようなログ（時刻・小さなキャラクター・セッション名かジョブ名・中身を 1 行ずつ。`src/activity.ts`）、右の列にオフィスにいる人のキャラクターとエージェントの説明（設定の `agents.entries.<id>.description`）を出す。行や顔を押すとその人へカメラが寄り、行の右の矢印でそのセッションを開く。

## 決まり

- アイコンはアプリの Hugeicons（`app/src/main/res/drawable/ic_huge_*.xml`）を `scripts/icons.mjs` が SVG にしたもの（`src/icons.generated.ts`。手で直さない）。足すときは `NAMES` に名前を足す

- `src/office-state.ts` はアプリの `AgentOffice.kt`（`officeAgents`・`DeskTracker`・`setAgents` に渡す中身）と `AgentLayout.kt`（`ordered`・`visible`・`withVisibility`）と同じ決まり。どちらかを変えたら両方を直す
- 見た目と動きは `office.js` を直す（アプリと Web の両方に効く）

## 行動記録（選んだ日の動きを作り直してプレビュー・動画にする）

ページ右上の時計のアイコン（「行動記録」）から開く。日付と時間帯（開始・終了。1 日は朝 7 時から翌朝 7 時で、終了が開始以下なら翌日の時刻。既定は 7:00〜7:00 の 24 時間）を選び、「プレビュー」で 720 倍（1 時間が 5 秒。24 時間なら 2 分）に縮めて流し、「動画にする」で 1920×1080・30fps・H.264 の MP4 を書き出す（ファイル名 `claws-office-<日付>-<開始>-<終了>.mp4`）。速さは 720 倍で固定、選んだ時間帯はブラウザに覚える

- 絵はページと同じ並び（上の帯にログ・左下にオフィス・右の列にエージェントの紹介・右上の角に日付と時計）を、画面を撮らずに描いて作る（`src/replay-player.ts`）。オフィスは見えない所に置いた枠で描き、ほかは 2D で描く。光は記録の時刻のまま（朝・昼・夕方・夜）、人は 30 倍の速さで動く。乱数は固定で、何度作っても同じ動き
- ログは会話・ジョブの名前と「開始」「終了」だけ。中身は Gateway から返さない
- 動画は 1 コマずつ描いて WebCodecs で H.264 にし、mp4-muxer（MIT。画面のビルドに入る）で MP4 に組み立てる。別のタブへ移っても抜けずに続く（このページを閉じる・別のページへ移ると中止）。WebCodecs は https の Control UI でだけ使える
- 記録は Gateway の `replay.timeline`（`src/replay-timeline.ts`。worker の中で各エージェントの DB を読むだけで、書き込まない）。読む表は OpenClaw の内部の形なので、OpenClaw を更新して読めなくなったら、ここを直す。終わった日は Gateway の中に覚えておく（16 日分）
- 手元で作るときは `replay/`（ヘッドレス Chrome と ffmpeg。上の「記録からオフィスの 1 日を再生する」）
