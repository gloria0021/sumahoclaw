# Tasks: ターミナルのブラウザ連携

**Input**: `specs/010-terminal-browser-links/`（spec・plan・research・data-model・contracts・quickstart）

**Tests**: 印・読み取りの段・URL・ログインのコードは純粋な関数で、帯の流れは ViewModel の単体テストで書く（憲章）。ブラウザ・認証アプリとの行き来は実機（quickstart Q1〜Q10）。

`M` = `app/src/main/kotlin/jp/miyavi/android/sumahoclaw`、`T` = `app/src/test/kotlin/jp/miyavi/android/sumahoclaw`、`R` = `app/src/main/res`

US3（localhost への戻り）は保留（2026-12-03）。このタスクには入れない。

## Phase 1: Setup

- [x] T001 [P] `R/values/strings.xml`: `contracts/terminal-browser-ui.md` の文言 8 つ（日本語だけ）。同じ変更で `scripts/translate-strings.py` を流し、`app/src/l10n/` の訳も入れる

## Phase 2: Foundational（US1・US2 の両方が使う）

- [x] T002 [P] `M/feature/terminal/TerminalOutputScanner.kt`: 出力の読み取りの段（research R5、data-model）。塊の境目で切れた `ESC` と `ESC ]` … `BEL` / `ESC \` を持ち越す（最長 8 KiB）、OSC 8 の見えている文字と URL（`LinkText`）、色を除いた今の行。合言葉が無いときはアプリの印を読まない（`LoginCode` は T012、`CliOpen` / `Prompt` は T018 でつなぐ）
- [x] T003 [P] `T/feature/terminal/TerminalOutputScannerTest.kt`: 塊の境目（1 バイトずつ流しても同じ結果）、8 KiB 超え、印以外を 1 バイトも変えずに通すこと（`Text` を全部つなぐと元の出力から印を除いたものになる）、OSC 8 の文字、`http` 以外の OSC 8 を覚えないこと
- [x] T004 `M/feature/terminal/TerminalViewModel.kt`: `listen()` と `start()` のつなぎ直しの `buffer` を、`appendOnMain()` の前に `TerminalOutputScanner` に通す。解析は受け取ったコルーチンで行い、メインスレッドにはエミュレータへの追加だけを渡す。今の看板の差し込み（`clearScreenEnd`・`withBanner`）を壊さない
- [x] T005 `M/feature/terminal/TerminalBrowserState.kt`: 帯の状態 `request: StateFlow<BrowserRequest?>` と OSC 8 の文字（data-model）、差し替え・閉じる・開けなかった・`clear()`。閉じた鍵は T006 の保存に書く。`TerminalViewModel` は `browserRequest`・`dismissBrowserRequest()`・`browserOpenFailed()` で渡し、`reopen()` で消す
- [x] T006 [P] `M/core/data/TerminalRepository.kt`: `TerminalIdStore` に合言葉（`<会話の鍵>#browser`）と閉じた帯の鍵（`<会話の鍵>#dismissed`、最大 16 個）の読み書きを足す。`forget()`・`put(key, null)` で一緒に消す。`SharedPreferencesTerminalIdStore` と、テストの偽物を合わせる
- [x] T007 [P] `M/feature/terminal/BrowserLauncher.kt`: `openInBrowser()`（`ACTION_VIEW`、`CATEGORY_BROWSABLE`、`FLAG_ACTIVITY_NEW_TASK`。`webUri()` で `http`・`https` だけ。開けなければ false）と `copySensitive()`（`ClipDescription.EXTRA_IS_SENSITIVE` を付ける）
- [x] T008 `M/feature/terminal/TerminalBrowserBar.kt`: 帯（`contracts/terminal-browser-ui.md`）。`GlassPanel`（`NOTICE_OPACITY`）、見出し・コード・URL・操作（`FlowRow`）・閉じる、開けなかったときの表示、`liveRegion`。状態とコールバックだけを受ける
- [x] T009 `M/feature/terminal/TerminalScreen.kt`: 帯を `StatusPanel` と同じ `Box` の上部に積む（`Column`、`AnimatedVisibility` の `expandEnter()` / `shrinkExit()`）。ターミナルの配色（`terminalChromeScheme`）の中で描く。ブラウザで開く・コピーは `BrowserLauncher` に、閉じるは ViewModel に

**Checkpoint**: 出力が今までどおり表示され（看板・色・つなぎ直しを含む）、`TerminalOutputScannerTest` が通る

## Phase 3: US1 出力の URL を押してスマホのブラウザで開く (P1) 🎯 MVP

**Goal**: URL を押せば開く（折り返し・OSC 8 を含む）。ログインのコードは帯に出る。B 型はコードを貼れる

**Independent Test**: quickstart Q1（`gh auth login -w`）・Q4（折り返し・OSC 8）・Q3 の貼り付けの部分

- [x] T010 [P] [US1] `M/feature/terminal/TerminalUrlFinder.kt`: 論理行の中で、押した位置を含む OSC 8 の文字（新しいものから）か URL の形（research R3 の形と末尾の句読点・括弧の扱い）。論理行の組み立て（前後の折り返しを最大 32 行つなぐ）は `TerminalBrowserBar.kt` の `terminalUrlAtTap()`（Termux の `TerminalBuffer` を読むので単体テストの外）
- [x] T011 [P] [US1] `T/feature/terminal/TerminalUrlFinderTest.kt`: 折り返しをまたぐ URL、押した位置が URL の外・空白、末尾の `.`、OSC 8 の文字の当たり外れと新しいものが先
- [x] T012 [P] [US1] `M/feature/terminal/LoginCodeFinder.kt`: research R6（手がかりの語 ＋ 同じ行か続く 2 行の `XXXX-XXXX` / `XXXX-XXXXX`、今のコマンドの出力の中で最も近い `https` の URL）。`TerminalOutputScanner` から `LoginCode` を出す
- [x] T013 [P] [US1] `T/feature/terminal/LoginCodeFinderTest.kt`: `gh` と `codex --device-auth` の出力の文言（ホストの CLI で確かめた文言を写す）、コードが次の行にある形、UUID・コミットのハッシュ・URL だけの行・手がかりの語だけの行では見つけないこと
- [x] T014 [US1] `M/feature/terminal/TerminalBrowserState.kt`: `LinkText` を覚える（同じ組は 1 つ、256 個まで）。位置ではなく文字で覚える（画面の大きさが変わると折り返しが詰め直され、位置が崩れるため。research R4 を 2026-12-03 に改めた）
- [x] T015 [US1] `M/feature/terminal/TerminalScreen.kt`: `onSingleTapUp` で `getColumnAndRow(event, false)` → リンクの範囲 → URL の形の順に探し、見つかれば `BrowserLauncher` で開いてキーボードを出さない。開けなければ ViewModel に `openFailed` の帯を頼む。見つからなければ今までどおり
- [x] T016 [US1] `M/feature/terminal/TerminalViewModel.kt`: `LoginCode` を受けたら `LOGIN_CODE` の帯を出す（閉じた鍵と同じなら出さない）
- [x] T017 [US1] `T/feature/terminal/TerminalBrowserStateTest.kt`: コードの帯が出る・後から URL が足される・閉じた鍵は読み直しても出ない・閉じた鍵は 16 個まで・開けなかった帯・OSC 8 の文字の数（ViewModel はエミュレータと画面のスレッドを持つので、帯の出し入れを分けて確かめる）

**Checkpoint**: quickstart Q1・Q4・Q5・Q7・Q8・Q10 が通る。B 型（Q3）は URL を押して開き、貼り付けで入れられる

## Phase 4: US2 CLI がブラウザを開こうとしたら帯で知らせる (P2)

**Goal**: `BROWSER` を使う CLI が開こうとした URL が、1 秒以内に帯に出る。コマンドが終わると帯が消える

**Independent Test**: quickstart Q6（`python3 -m webbrowser`）・Q3・Q9（`zsh`）

- [x] T018 [P] [US2] `M/core/data/TerminalBrowserHook.kt`: 合言葉（16 バイトの乱数の 16 進）、準備のコマンドの 1 行目（`contracts/terminal-markers.md`）、アプリの印の読み取り（`open` の base64・2,048 バイト・`http`・`https`、`prompt`、`BEL` / `ESC \`）。`TerminalOutputScanner` から `CliOpen` / `Prompt` を出す
- [x] T019 [P] [US2] `T/core/data/TerminalBrowserHookTest.kt`: 合言葉の一致・不一致、終わりの 2 種、base64 の誤り、長すぎ、`http` 以外、引用（作業フォルダに `'` を含む）。`/bin/sh`・`bash` があれば本物のシェルで準備のコマンドを流し、`"$BROWSER" https://example.com` が `open` の印を、次のプロンプトが `prompt` の印を出すこと（`PROMPT_COMMAND` が空・既にある、の両方）
- [x] T020 [US2] `M/feature/terminal/TerminalViewModel.kt`: 新しく開いたとき（`repository.open` のあと）に合言葉を作って保存し、準備のコマンドを送ってから作業フォルダへの移動（または `clear`）を送る。看板は常に `bannerPending` で消したあとに描く。つなぎ直しでは送らず、保存した合言葉をスキャナに渡す
- [x] T021 [US2] `M/feature/terminal/TerminalViewModel.kt`: `CliOpen` で `CLI_OPEN` の帯を出す（勝手には開かない）。`Prompt` で帯を閉じ、コードを探す区切りを新しくする
- [x] T022 [US2] `T/feature/terminal/TerminalBrowserStateTest.kt`・`TerminalOutputScannerTest.kt`: 合言葉の合う `open` で帯が出ること、合わない印では出ないこと、`prompt` で閉じること。送る順（準備 → 移動）は実機の Q6・Q9 で確かめる

**Checkpoint**: quickstart Q3・Q6・Q9 が通る。fish では帯が出ないが、作業フォルダへの移動と US1 は動く

## Phase 5: Polish

- [x] T023 [P] `docs/design/screens.md`: 「ターミナル（spec 002・005・010）」の節を足す（URL を押す、帯の置き場所・中身・閉じ方、準備のコマンドで画面が一度消えること）
- [x] T024 [P] `specs/010-terminal-browser-links/spec.md` の Status を実装済みに、`specs/002-terminal-file-viewer` / `005-terminal-files-polish` の関係する記述（新しく開いたときに打ち込むコマンド）に 010 への参照を足す
- [x] T025 `./gradlew lintDebug testDebugUnitTest` が通ること。`grep -rn "Color(0x\|\.sp\b" app/src/main` で増えていないこと
- [ ] T026 実機で quickstart Q1〜Q10 と見た目の確かめ（ライト / ダーク × スマホ / タブレット × 文字 100% / 200%、アニメーター 5x）

## Dependencies & Execution Order

- Phase 1 → Phase 2 → Phase 3（US1）→ Phase 4（US2）→ Phase 5
- Phase 2 の中: T002・T006・T007 は並べられる。T003 は T002 のあと、T004・T005 は T002 のあと、T008 は T001 のあと、T009 は T005・T007・T008 のあと
- US1 の中: T010・T012 は並べられる（T011・T013 はそれぞれのあと）。T014 は T004 のあと、T015 は T010・T014 のあと、T016 は T012 のあと、T017 は T016 のあと
- US2 は US1 の帯（T005・T008・T009）に乗る。T018 → T019、T020・T021 は T018 のあと、T022 は T021 のあと

## Implementation Strategy

- **MVP**: Phase 1〜3（US1）。これだけで `gh`・`codex --device-auth`・`claude`・`agy`・`cloudflared` を、URL を押してスマホから通せる
- **次**: Phase 4（US2）で、URL を探して押す手間を無くす
- 各 Checkpoint で実機に入れて確かめる（ワイヤレスデバッグの `installDebug`）
