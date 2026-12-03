# Contract: 準備のコマンドとアプリの印

US2（CLI が開こうとした URL）と FR-005（コマンドが終わった）のために、ターミナルを新しく開いたときシェルに送る 2 行と、シェルからアプリへの知らせの形。research R7〜R9。

- 実装: `core/data/TerminalBrowserHook.kt`（準備のコマンドを作る・印を読む純粋な関数）、`feature/terminal/TerminalOutputScanner.kt`（R5 の読み取りの段）
- 送るとき: `TerminalViewModel.start()` で新しく開いたときだけ（つなぎ直しでは送らない）。作業フォルダへの移動（`changeDirectoryCommand`）の前に送り、最後の `clear` で打ち込んだ文字を画面から消す
- 合言葉 `<N>`: 16 バイトの乱数の 16 進（32 文字）。`terminal_ids` に `<会話の鍵>#browser` で保存する

## アプリの印

```text
ESC ] 7770 ; sumahoclaw ; <N> ; open ; <URL の base64> BEL
ESC ] 7770 ; sumahoclaw ; <N> ; prompt BEL
```

- 終わりは `BEL`（`\a`）か `ESC \`
- `<N>` が保存した合言葉と一致しない・形が違う印は、アプリの印として扱わず、そのままエミュレータへ渡す（Termux は知らない OSC を読み捨てるので画面には出ない）
- `open` の URL は base64（改行なし）。読めない・`http`・`https` でない・2,048 バイトを超えるものは捨てる
- 印はエミュレータへ渡さない

## 準備のコマンド（2 行）

POSIX の `sh`・`bash`・`zsh` で動く形にする。2 行に分けて送る。1 行目が準備、2 行目が作業フォルダへの移動と画面の消去。
`fish` などでは 1 行目が文法の誤りで失敗するが、2 行目は動き、`clear` で誤りの表示も消える（作業フォルダへの移動を失わない）。

1 行目（読みやすく折ったもの。実際は改行の無い 1 行 ＋ `\r`。先頭に空白を 1 つ置き、`HISTCONTROL=ignorespace` の bash では履歴に残さない）:

```sh
f="${TMPDIR:-/tmp}/sumahoclaw-open-<N の先頭 8 文字>"; \
printf '%s\n' '#!/bin/sh' \
  'u=$(printf %s "$1" | base64 | tr -d "\n")' \
  'printf "\033]7770;sumahoclaw;<N>;open;%s\007" "$u" 2>/dev/null >/dev/tty || printf "\033]7770;sumahoclaw;<N>;open;%s\007" "$u" >&2' \
  > "$f" && chmod 700 "$f" && export BROWSER="$f"; \
if [ -n "$ZSH_VERSION" ]; then \
  _sumahoclaw_prompt() { printf '\033]7770;sumahoclaw;<N>;prompt\007'; }; eval 'precmd_functions+=(_sumahoclaw_prompt)'; \
elif [ -n "$BASH_VERSION" ]; then \
  PROMPT_COMMAND="printf '\033]7770;sumahoclaw;<N>;prompt\007'${PROMPT_COMMAND:+;$PROMPT_COMMAND}"; \
fi
```

2 行目: `cd -- '<作業フォルダ>' && clear`（今の `changeDirectoryCommand`）。作業フォルダが無い・同じなら `clear` だけ。

- 引用は `changeDirectoryCommand` と同じ（シングルクォートの中の `'` は `'\''`）
- `export BROWSER` と `PROMPT_COMMAND` はそのシェルの中だけ。設定ファイル・Gateway の設定・ほかの PTY には触れない（FR-006）
- スクリプトは `${TMPDIR:-/tmp}` に残る（中身は合言葉と印だけで秘密を含まない）。消すのは OS の一時置き場の片付けに任せる
- `zsh` の配列への追加は `eval` に包む（`sh` が 1 行を読むときに文法の誤りにしないため）
- `/dev/tty` を開けないとき（端末の無い所から呼ばれた）は、標準エラーに書く
- `HISTCONTROL` に空白の無視が無いシェルでは、履歴に残る。履歴に残っても、合言葉で受け付けるのはこの PTY のアプリだけ
- 2 行目の `clear` で、看板（spec 005）は今の仕組み（`bannerPending`）で消したあとに描かれる。作業フォルダへ移らないときも `clear` を送るので、看板は常に `bannerPending` で描く

## 確かめ

- `TerminalBrowserHookTest`: 印の読み取り（合言葉の一致・不一致、`BEL` / `ESC \`、base64 の誤り、長すぎ、`http` 以外）、準備のコマンドの引用
- `TerminalOutputScannerTest`: 塊の境目で切れた印、8 KiB を超えた並び、アプリの印以外は 1 バイトも変えずに通すこと
- `TerminalBrowserHookTest` の `realShell_*`（`/bin/sh`・`bash`・`python3` があるときだけ）: 準備のコマンドを流し、`"$BROWSER" <URL>`（`&` と `'` を含む URL）と `python3 -m webbrowser` が `open` の印を、bash の次のプロンプトが `prompt` の印を出すこと。前からある `PROMPT_COMMAND` も動き続けること
