# Research: ターミナルのブラウザ連携

**Feature**: `specs/010-terminal-browser-links/spec.md` ／ **Date**: 2026-12-03

調べた版: Gateway 2026.11.13、Termux `terminal-view` / `terminal-emulator` v0.118.3、ホストの `xdg-open`（Debian 13）。

## R1. 通したいログインの型

**Decision**: CLI のログインを 3 つの型に分け、A 型と B 型を US1・US2 で通す。C 型（US3）は保留にする。

| 型 | 流れ | CLI | 通し方 |
|---|---|---|---|
| A（デバイス認証） | CLI が URL とコードを出す。ブラウザでコードを入れる。CLI は待つだけ | `gh auth login -w`、`codex login --device-auth`、`cloudflared tunnel login`（コードは無い。許可すれば CLI が自分で受け取る） | US1（URL を押す・コードの帯）、US2（CLI が開こうとした URL の帯） |
| B（コードを貼る） | ブラウザで認証すると、ページにコードが出る。それをターミナルに貼る | `claude auth login`・`claude setup-token`、`agy` | US1（URL を押す）＋既存の貼り付け、US2 |
| C（localhost へ戻る） | 認証の最後にブラウザが `http://localhost:ポート` へ戻る | `codex login`（既定。1455）、`wrangler login`（8976） | US3（保留）。`codex` は `--device-auth`、`wrangler` は API トークンの環境変数で避けられる |

**Rationale**: 2026-12-03 にマスターが挙げた CLI（GitHub・Claude・ChatGPT・Cloudflare・Antigravity）は、A・B 型だけで全部通せる（C 型にも逃げ道がある）。US3 はスマホ側の待ち受け・常駐の通知・Gateway への中継が要り、作りが大きい（原則 VI）。

**確かめたこと**: ホストの CLI のヘルプで、`codex login` に `--device-auth` がある、`claude auth login` がある、`gh auth login` に `-w` がある、`cloudflared tunnel login` が `login.cloudflareaccess.org` から結果を受け取ることを確かめた。`claude` の B 型（コードを貼る）・`codex` の既定の戻り先（1455）・`wrangler` の戻り先（8976）は、実際のログインでは確かめていない。実機の関門（quickstart Q3〜Q6）で確かめる。

**Alternatives considered**: US3 も今回入れる → 避けられない CLI がまだ無いので見送る。Gateway 側でブラウザを動かす → 範囲外（spec の Assumptions）。

## R2. ブラウザの開き方

**Decision**: `Intent.ACTION_VIEW`（`CATEGORY_BROWSABLE`、`FLAG_ACTIVITY_NEW_TASK`）で端末の既定のブラウザに渡す。会話のリンクで使っている Partial Custom Tabs（`rememberChatLinkOpener`）は使わない。開けなければ（`ActivityNotFoundException`）帯に「開けませんでした」と「URL をコピー」を出す。開くのは `http`・`https` だけ（`webUri()` と同じ判定）。

**Rationale**: spec の Clarification（2026-11-30）。Custom Tabs はアプリのタスクの中で開くので、認証アプリへ切り替えて戻ったときに閉じたり作り直されたりしうる。別のタスクで開いたブラウザは、ページの状態をブラウザが持つ。

**Alternatives considered**: Custom Tabs（会話と同じ） → 上のとおり。WebView → Google などが埋め込みのブラウザでのログインを拒む。

## R3. 出力の URL を押して開く（FR-001）

**Decision**: `TerminalViewClient.onSingleTapUp` で、`TerminalView.getColumnAndRow(event, false)` から押した桁と行を取る。その行を、前後の折り返し（`TerminalBuffer.getLineWrap(row)` が true の行）とつないで 1 本の論理行にし、押した位置を含む URL を探す。見つかれば開き、キーボードは出さない。見つからなければ今までどおりキーボードを出す。

- URL の形: `https?://` から、空白・制御文字・`<>"'` と行末までの文字。末尾の `.,;:!?)]}` は、対応する開き括弧が URL の中に無ければ外す
- 論理行は前後とも最大 `MAX_WRAPPED_ROWS`（32 行。80 桁で 2,560 文字）まで
- 長押し（文字の選択）は今のまま

**Rationale**: Termux の `TerminalView` は URL を押せる仕組みを持たない（Termux アプリ本体の `TermuxTerminalViewClient` が持つ）。押した位置と画面の文字を読む API（`getColumnAndRow`・`getSelectedText`・`getLineWrap`）は公開されている（v0.118.3 の `javap` で確認）。

**Alternatives considered**: 長押しのメニューに「URL を開く」→ 1 手多い。出力の URL をすべて下線付きにする → エミュレータの描画に手を入れることになり、Termux の部品を改造しない方針に合わない（001 research R9）。

## R4. 文字に埋め込まれた URL（OSC 8。FR-002）

**Decision**: Termux v0.118.3 のエミュレータは OSC 8 を扱わない（`TextStyle` に URL の置き場が無く、知らない OSC は読み捨てる）。そこで、Gateway からの出力をエミュレータに渡す前にアプリで読み（R5 の読み取りの段）、OSC 8 の開始から終了までに見えている文字と URL の組（**OSC 8 の文字**、data-model の `TerminalLink`）を覚える。押したとき（R3）は、押した論理行の中で、押した位置を含む OSC 8 の文字を新しいものから探し、無ければ URL の形を探す。

- 位置ではなく文字で覚える。画面の大きさが変わる（ピンチ・回転・キーボード）と、エミュレータは折り返しを詰め直して行の位置が変わるため。スクロールの数を数えて位置を追う方法は、大きさの変化で崩れるのでやめた（2026-12-03、実装時）
- 持つのは新しい 256 個まで。同じ文字と URL の組は 1 つにまとめる。ターミナルを開き直す・出力を読み直すときに捨てる
- `http`・`https` 以外の URL（`file://` など。`ls --hyperlink` が出す）は覚えない
- 同じ文字が別の URL で何度も出たら、新しいほうを開く

**Rationale**: 「Click here to authenticate」（agy）のように、URL を見せずに文字だけ出す CLI がある。エミュレータを改造せずに、外側で文字を覚えれば足りる。

**Alternatives considered**: OSC 8 の URL を帯に出す → ログと無関係なリンク（`gh pr list` など）でも帯が出て SC-004 を破る。Termux の部品を手元で改造して URL を持たせる → 保守が重い。位置（通しの行と桁）で覚える → 上のとおり大きさの変化で崩れる。

## R5. 出力の読み取りの段

**Decision**: `TerminalViewModel.listen()` と `start()`（つなぎ直しの `buffer`）から `appendOnMain()` に渡す前に、1 つの読み取りの段（`TerminalOutputScanner`）を通す。この段は:

1. アプリの印（R7 の OSC 7770）を見つけたら取り除き、出来事として返す（エミュレータには渡さない）
2. OSC 8 の開始・終了を見つけたら、間の見えている文字と URL を覚える（エミュレータには今までどおり渡す。R4）
3. 色や移動の制御を除いた文字を行ごとにまとめ、1 行ずつログインのコード（R6）を探す（行はためない）

制御の並び（`ESC ]` … `BEL` / `ESC \`）が `terminal.data` の塊の境目で切れても読めるよう、状態を持つ（最長 8 KiB。超えたら捨てて文字として通す）。アプリの印以外の並びは、1 バイトも変えずにエミュレータへ渡す。

**Rationale**: 出力が通るのは `terminal.data` → `appendOnMain()` の 1 本だけ。ここで読めば、つなぎ直しの `buffer` でも同じ処理になり、プロセスが作り直されても帯を作り直せる（R9）。重い解析を描画と重ねないため、読み取りは画面のスレッドの外（`Dispatchers.Default`）で行い、画面のスレッドには帯の更新とエミュレータへの追加だけを渡す（原則 I）。

**Alternatives considered**: 画面の文字（`getTranscriptText()`）を描き直しのたびに読む → 2,000 行の写しを毎回作り、重い。

## R6. ログインのコードの見つけ方（FR-004）

**Decision**: 色を除いた行で、次の両方を満たすものをログインのコードとする。

- 手がかりの語: `one-time code`・`user code`・`device code`・`verification code`・`enter the code`・`enter this code`（大文字小文字を問わない）を含む行
- コードの形: その行か、続く 2 行の中の `\b[A-Z0-9]{4,5}-[A-Z0-9]{4,5}\b`（`gh` は `XXXX-XXXX`、`codex` は `XXXX-XXXXX`）

コードの帯の URL は、同じコマンドの出力（R8 の区切りの後）の中で、コードより前で最も新しい `https` の URL（`codex` は URL が先）。無ければ、コードの後に最初に出た `https` の URL を後から足す（`gh` はコードが先）。どちらも無ければ、コードと「コピー」だけを出す。

**Rationale**: SC-004（関係ないコマンドで帯を出さない）。手がかりの語とコードの形の両方が要るので、ログの中の UUID やハッシュでは出ない。`gh`（「First copy your one-time code: %s」）と `codex --device-auth`（「2. Enter this one-time code」の次の行にコード）の文言は、手元の CLI の実行ファイルの文字列で確かめた（gh・codex 0.172.0）。実際の出力は quickstart Q1・Q2 で確かめる。

**Alternatives considered**: URL だけで帯を出す → ログで頻繁に出る。CLI ごとに決まった文言を持つ → CLI の更新で壊れる。

## R7. CLI がブラウザを開こうとしたことを知る（FR-006〜008）

**Decision**: ターミナルを新しく開いたとき、作業フォルダへの移動と同じ方法（005: 開いた直後に打ち込むコマンド）で、そのシェルにだけ次を用意する（**準備のコマンド**。`contracts/terminal-markers.md`）。

- ブラウザの代わりの小さなスクリプトを `${TMPDIR:-/tmp}` に作り（権限 700）、`BROWSER` にそのパスを入れる。スクリプトは URL を base64 にして、合言葉を含むアプリの印（OSC 7770）を `/dev/tty` に書き、0 で終わる
- 合言葉は、開くたびにアプリが作る 128 ビットの乱数（R9 で保存）

`BROWSER` を見る経路: `gh`（`GH_BROWSER`・`BROWSER`）、Python の `webbrowser`、`xdg-open`（画面の無いとき `BROWSER` を使う。ホストの `/usr/bin/xdg-open` で確認）を呼ぶ CLI（Node の `open`・Go の `pkg/browser` など）。Gateway のプロセスには `DISPLAY`・`WAYLAND_DISPLAY`・`XDG_CURRENT_DESKTOP` が無い（ホストで確認）ので、`xdg-open` は `BROWSER` を使う。

**Rationale**: Gateway の `terminal.open` は環境変数を受け取らない（2026.11.13 の `TerminalOpenParamsSchema` は `agentId`・`sessionKey`・`catalog`・`cols`・`rows` だけ。spec の Assumption のとおり）。シェルの設定ファイルや Gateway の設定には触れない（FR-006）。印を `/dev/tty` に書くのは、CLI がブラウザの出力を捨てる・読むことがあるため。

**注意**: デスクトップの画面がある PC で Gateway を動かし、PTY に `DISPLAY` などが渡っている場合は、`xdg-open` が PC の画面のブラウザを開き、帯は出ない。そのときも US1（URL を押す）で通せる。準備のコマンドで `DISPLAY` を消すことはしない（PC の画面のアプリを開く操作を壊すため）。

**Alternatives considered**: `terminal.upload` でスクリプトを置く → Gateway が一時置き場を「しばらくして」消すので、長く使う PTY で `BROWSER` が消える。`BROWSER` にコマンド文字列を直接入れる → `xdg-open`・`gh`・Python で書き方の解釈が違う。

## R8. 「コマンドが終わった」を知る（FR-005）

**Decision**: 準備のコマンドで、プロンプトを出す直前にアプリの印（OSC 7770 の `prompt`）を書くようにする。`bash` は `PROMPT_COMMAND` の先頭に足し、`zsh` は `precmd_functions` に足す。それ以外のシェルでは何もしない。印を受けたら、帯を閉じ、コードを探す区切り（R6）を新しくする。

**Rationale**: 「プロンプトに戻った」を出力の見た目から当てるのは難しい（プロンプトの形は人それぞれ）。シェルに知らせてもらえば確実。`fish` などでは帯は自分で閉じるまで残る（spec の Assumption）。

**Alternatives considered**: OSC 133（シェル統合の標準）を使う → 利用者のシェルが既に出している場合と重なり、合言葉で見分けられない。アプリの印にそろえる。

## R9. 合言葉と帯の保存（FR-005・007）

**Decision**:

- 合言葉は、会話ごとの PTY の番号と一緒に `terminal_ids`（`SharedPreferences`）に保存する。つなぎ直し（`terminal.attach`）では準備のコマンドを打ち直さない（動いているプログラムに打ち込まない）。保存した合言葉で印を見分ける。合言葉が無い PTY（この機能より前に開いた・別の端末で開いた）では、US2 の帯は出ない
- 帯の中身は保存しない。プロセスが作り直されたら、Gateway のつなぎ直しの `buffer` を R5 の段に通して作り直す。自分で閉じた帯は、その鍵（コードがあればコード、無ければ URL のハッシュ）を会話ごとに最大 16 個保存し、作り直しても出さない
- 帯の出し入れは、Android に頼らない `TerminalBrowserState` に分け、単体テストで確かめる（ViewModel はエミュレータと画面のスレッドを持つため）

**Rationale**: 帯の正本は出力そのもの（原則 III に近い考え方）。保存するのは「閉じた」という操作だけで足りる（原則 V）。

**Alternatives considered**: 帯を Room に保存 → 出力と食い違ったときの扱いが要り、重い。

## R10. 帯の見た目（FR-004・008）

**Decision**: ターミナルの画面の上部（TopAppBar の下）に、ガラスの面（`GlassPanel`、`NOTICE_OPACITY`）で浮かせる。今の状態の表示（`StatusPanel`）と同じ置き方。出入りは `expandEnter()` / `shrinkExit()`。中身は 1 つだけ（新しい依頼が来たら差し替える）。詳細は `contracts/terminal-browser-ui.md`。

**Rationale**: AGENTS.md 2.10（画面の上に浮く面だけをガラスにする）。シート・ダイアログは使わない（spec の Clarification。認証アプリと行き来すると閉じる心配がある）。

**Alternatives considered**: Snackbar → 時間で消え、FR-005 に合わない。下の特殊キーの行の上 → キーボードと重なり、狭い。
