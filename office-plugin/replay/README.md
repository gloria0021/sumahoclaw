# 記録からオフィスの 1 日を再生する（SNS 向けの動画）

Gateway に残っている記録から、指定した日のオフィスの動きを作り直し、早送りの動画にする。1 日をその場で撮らなくても、記録が残っている日なら何度でも作れる。

```bash
# 1. 状態の並び（タイムライン）を書き出す。時刻と種類だけで、本文は書き出さない
node office-plugin/replay/extract.mjs --date 2026-12-08 --out timeline.json

# 2. 早送りして MP4 にする（既定は 1 日を 120 秒、1080x1920、30fps）
node office-plugin/replay/record.mjs --timeline timeline.json --out office.mp4 --gpu vulkan
```

- `extract.mjs`: オフィスに出している 4 体（Claws Office の並びとキャラクター）について、各エージェントの DB の写しから、実行の始まりと終わり（`trajectory_runtime_events`。会話か自動化か、利用者が起こしたか）と、未読（利用者が起こしたものでない実行が返事を残した・自動化の結果が会話に届いた時刻から、利用者が次に頼むまで。上限 `--unread-max-min`、既定 180 分）を取る。既読の時刻は記録に無いので、未読は近似
- `replay.html` / `replay.js`: タイムラインをオフィス（`app/src/main/assets/office/office.js`）に流す。上に日付と時計を重ね、18 時から朝 6 時までは夜のテーマ。乱数は固定（`?seed=`）で、毎回同じ映像になる。ブラウザで開けばそのまま早送りで流れる
- `record.mjs`: リポジトリを手元の HTTP で配り、ヘッドレスの Chrome で 1 コマずつ進めて撮り、ffmpeg で MP4 にする。`--gpu vulkan` で GPU を使う（使わなければ SwiftShader で約 5 倍遅い）。`--frames 90` で先頭だけ試せる

調整: `--seconds`（動画の長さ）、`--minDesk`（短い実行も見えるよう、机にいる最短の秒。動画の上の秒）、`--minUnread`、`--size`、`--fps`、`--seed`。

動きの決まりは office.js のまま（コマ送りの口 `preview.setManual` / `preview.step` を使う）。キャラクターは普段どおりの速さで歩き、状態だけが早送りで変わる。
