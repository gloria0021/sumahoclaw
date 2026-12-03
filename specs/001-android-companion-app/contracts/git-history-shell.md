# Contract: 使い捨てのシェルで読む Git の履歴

会話のメニューの「履歴」（FR-019a）は、Gateway の `terminal.*` で使い捨てのシェルを開き、`git log` / `git show` を 1 回だけ流して閉じる（spec 005 の `contracts/file-ops-shell.md` と同じ経路。`TerminalRepository.runOnce`）。
Gateway（2026.11.10）には履歴の RPC が無い。`sessions.diff` の `scope: "commit"` は、既定のブランチより先のコミット（`base..HEAD`）しか受け付けず、main の上では `unknown_commit` になるので使わない。

- 実装: `core/data/GitHistory.kt`（送る 1 行・出力の読み取り・グラフの列）、`GitHistoryRepository.kt`
- 権限: `operator.admin`（ターミナルと同じ）。使えない接続ではメニューに出さない
- 時間切れ: 30 秒

## 送る入力

```
unset HISTFILE
stty -echo; printf '\036%s:b\036' '<NONCE>'; sh -c '<SCRIPT>' sumahoclaw-git <MODE> '<ROOT>' <ARGS>; printf '\036%s:%s\036\n' '<NONCE>' "$?"
```

- `<MODE>` が `log` なら `<ARGS>` は 飛ばす件数・読む件数（1 ページ 200 件 ＋ 続きがあるかを見る 1 件）。`show` なら コミット・差分の上限（512 KiB）。`merged` なら ブランチの名前（`refs/heads/` を除いた名前）
- `<ROOT>` は会話の作業フォルダ（`cwd`）の絶対パス（`merged` は元のリポジトリ `worktree.repoRoot`。無ければ `cwd`）。引数はすべてシングルクォートで包む
- `<NONCE>` は毎回の UUID。印の `\036` は送る文字では書かないので、打ち返された入力を印と取り違えない

## 出力

- 始めの印 `\036<NONCE>:b\036` と終わりの印 `\036<NONCE>:<CODE>\036` の間に base64 の塊。端末の改行の変換・制御文字で崩れないよう、Git の出力はすべて base64 にする（塊の中の改行は読み飛ばす）
- `log`: 塊 1 つ。1 件は `%H %P %D %an %at %s` を `\x1f` で区切り `\x1e` で終える（`--topo-order --decorate=full`、HEAD と `--branches='openclaw/*' --remotes='*/openclaw/*'` から。まだ入っていない並行開発の枝を見せる）
- `show`: `.` で区切った塊 3 つ。頭（`%H %P %D %an %at %B`）／ `--numstat -z -M` ／ パッチ（`head -c` で上限まで）。マージは `--diff-merges=first-parent`（一番目の親との差分）
- `merged`: 塊 1 つ。`yes <既定のブランチ>` か `no <既定のブランチ>`（`refs/` を除いた名前）。既定のブランチは `origin/HEAD`、無ければ origin/main・origin/master・main・master の順。`git merge-base --is-ancestor` で、ブランチの先頭が既定のブランチに入っているかを見る。「マージを依頼して終える」（FR-033a）で、差分が 0 のときに終えてよいかを確かめるのに使う
- `<CODE>`: 0 = 読めた、3 = Git のリポジトリでない、4 = 作業フォルダが無い、5 = コミットが無い（`log`）・見つからない（`show`）・ブランチが無い（`merged`）、1 = そのほか（`merged` で既定のブランチが無い・`merge-base` が失敗したときも）
- `refs/remotes/<名前>/HEAD` は飾りなので出さない

## グラフ

- `--topo-order` の並びに、待っている親のハッシュを持つ列を割り当てる。一番目の親は同じ列、ほかの親は既に待っている列か空いた列へ。空いた列は使い直す
- 列 0 が本流（HEAD の一番目の親をたどる列）。HEAD より新しい並行開発の枝が先に来ても、列 0 は HEAD のために空けておき（HEAD が来るまで線を引かない）、HEAD はほかの枝から待たれていても列 0 に置く。読んだ分の全体で割り当て直す（続きのページを足しても上の行は変わらない）
- 確かめ: `GitHistoryTest`（一時のリポジトリで、ページ送り・ブランチとタグ・名前の変更・マージ・二進・差分を切ったとき・まだ入っていない並行開発の枝・`merged` を読む）、`WorktreeFinishTest`（終えてよいかの判断と、集計中のままの差分を 0 件にしないこと）
