# Contract: ターミナルのブラウザの帯と、URL を押す操作

US1・US2 の画面の決まり。research R2〜R4・R10。見た目の正は `AGENTS.md` と `docs/design/screens.md`（実装と同じ変更で「ターミナル（spec 002・005・010）」の節を足す）。

## URL を押す（FR-001〜003）

- ターミナルの本文を 1 回押したとき、押した行を折り返しの前後とつなぎ、押した位置を含む OSC 8 の文字があればその URL、無ければ押した位置を含む URL の形を探す。押した所が空白・文字の無い所なら探さない（行の右の空いた所を押してキーボードを出せるように）。見つかれば端末のブラウザで開き、キーボードは出さない。見つからなければ今までどおりキーボードを出す
- 開くのは `ACTION_VIEW`（別のタスク）。Custom Tabs・シート・埋め込みのブラウザでは開かない
- 長押し（文字の選択）・ピンチ（文字の大きさ）は今のまま
- 押した反応（ripple）は付けない（端末の本文は今も押した反応を描かない）
- 開けなかったら、帯を `openFailed` で出す（下の「開けなかったとき」）

## 帯

- 置き場所: 本文の上部（TopAppBar の下）に浮かせる。今の状態の表示（`StatusPanel`）と同じ `Box` の `TopCenter`、外側の余白 `Spacing.l`。状態の表示が出ているあいだは、帯をその下に積む（`Column`、間は `Spacing.s`）
- 面: `GlassPanel`（`NOTICE_OPACITY`、角 `shapes.extraLarge`）。ターミナルの配色（`terminalChromeScheme`）で描く（暗い本文の上で読めるように。特殊キーの行と同じ）
- 幅: 本文の幅いっぱいから外側の余白を引いた幅。大画面では 720dp まで
- 出入り: `expandEnter()` / `shrinkExit()`（ばね。時間を書かない）。差し替えは中身だけを替え、面は出し直さない
- 1 件だけ出す。新しい依頼で差し替える

### 中身

| 行 | 中身 | 文字 |
|---|---|---|
| 見出し | `CLI_OPEN`: 「ブラウザで開く URL があります」／`LOGIN_CODE`: 「ログインのコード」 | `titleSmall` |
| コード（あれば） | コード | `codeTextStyle()` を `titleMedium` の大きさで |
| URL（あれば） | URL（2 行まで、はみ出しは末尾を省く。全体は「URL をコピー」で取れる） | `labelMedium`、`onSurfaceVariant` |
| 操作 | 「ブラウザで開く」（URL があるとき。主操作）・「コードをコピー」（コードがあるとき）・「URL をコピー」（URL があるとき）・閉じる（アイコン） | `TextButton`、閉じるは `IconButton`（`ic_huge_close`） |

- 操作は横に並べ、入り切らなければ折り返す（`FlowRow`、間は `Spacing.s`）。文字 200% でも切れない
- 「ブラウザで開く」を押しても帯は消さない（認証の途中で戻ってきたときに残す。FR-005）
- コピーしたら、そのボタンの文字を「コピーしました」に替える（戻さない。次に押せばまたコピーする）。Snackbar は出さない（帯と重なる）
- コピーは `ClipData` に `ClipDescription.EXTRA_IS_SENSITIVE`（Android 13 以上）を付ける（コードを端末のクリップボードの表示に出さない。原則 IV）
- 閉じるアイコンには `contentDescription`（`terminal_browser_close_cd`）

### 開けなかったとき

- 見出しの下に「ブラウザで開けませんでした。URL をコピーしてブラウザに貼ってください」（`bodyMedium`、`error`）。「URL をコピー」を主操作にする

## 文言（`R/values/strings.xml`。日本語だけ。訳は `scripts/translate-strings.py`）

| 名前 | 文言 |
|---|---|
| `terminal_browser_open_title` | ブラウザで開く URL があります |
| `terminal_browser_code_title` | ログインのコード |
| `terminal_browser_open` | ブラウザで開く |
| `terminal_browser_copy_code` | コードをコピー |
| `terminal_browser_copy_url` | URL をコピー |
| `terminal_browser_copied` | コピーしました |
| `terminal_browser_open_failed` | ブラウザで開けませんでした。URL をコピーしてブラウザに貼ってください |
| `terminal_browser_close_cd` | 帯を閉じる |

## アクセシビリティ

- 帯は `liveRegion = Polite`（出たことを TalkBack が読む）
- URL を押して開く操作は、TalkBack では本文の選択と重なるので、帯の「ブラウザで開く」を代わりの操作とする（コードの帯・CLI の帯がある場合）
