# Data Model: ターミナルのブラウザ連携

**Feature**: `specs/010-terminal-browser-links/spec.md` ／ 調査は [research.md](./research.md)

どれもアプリの中だけの型で、Gateway には何も足さない（FR-012 の Gateway の API を足さない方針と同じ）。US3 の「戻りの待ち受け」は保留なので、ここには書かない。

## ブラウザの依頼（`BrowserRequest`）

帯に出す 1 件。同時に出すのは 1 件だけで、新しい依頼が来たら差し替える。

| 項目 | 型 | 説明 |
|---|---|---|
| `url` | String? | 開く URL（`http`・`https` だけ。`webUri()` で確かめる）。コードだけの依頼では null |
| `code` | String? | ログインのコード（R6）。無ければ null |
| `source` | `CLI_OPEN` / `LOGIN_CODE` / `TAP` | CLI が開こうとした（US2）／出力からコードを見つけた（US1）／押した URL を開けなかった |
| `key` | String | 閉じたことを覚える鍵。`code` があれば `code`、無ければ `url` の SHA-256 の先頭 16 桁（コードの URL が後から分かっても鍵は変わらない） |
| `openFailed` | Boolean | ブラウザで開けなかった（「開けませんでした」を出す） |

**決まり**

- `url` も `code` も無い依頼は作らない
- 帯は保存しない。消えるのは、自分で閉じる・プロンプトの印（R8）・新しい依頼で差し替え・ターミナルの開き直し（`reopen()`）のとき
- 同じコードの `LoginCode` がもう一度来たら、帯を差し替えずに、まだ無い `url` だけを足す
- `TAP` の帯は閉じても鍵を覚えない
- 秘密を外に出さない。`code` も `url` もログに書かない（原則 IV）

**状態の移り変わり**

```text
（無し） ──依頼を見つけた──▶ 出ている ──自分で閉じる──▶ 閉じた（key を覚える）
                              │
                              ├──プロンプトの印 / 開き直し──▶ （無し）
                              └──新しい依頼──▶ 出ている（差し替え）
```

## OSC 8 の文字（`TerminalLink`）

R4。文字に埋め込まれた URL を、見えている文字で覚える。

| 項目 | 型 | 説明 |
|---|---|---|
| `text` | String | OSC 8 の開始から終了までの、見えている文字（前後の空白を除く。512 文字まで） |
| `url` | String | 埋め込まれた URL（`http`・`https` だけ） |

**決まり**: 新しい 256 個まで（同じ組は 1 つにまとめて新しい側へ）。ターミナルを開き直す・出力を読み直すときに捨てる。

## 出力の読み取りの状態（`TerminalOutputScanner`）

R5。ViewModel が 1 つ持つ（回転を越える）。

| 項目 | 型 | 説明 |
|---|---|---|
| `nonce` | String? | 合言葉。無ければアプリの印を読まない（文字として通す） |
| `pending` | StringBuilder | 塊の境目で切れた `ESC` と OSC の途中（最長 8 KiB） |
| `line` | StringBuilder | 色を除いた今の行（4,096 文字まで） |
| `codes` | `LoginCodeFinder` | 手がかりの語からの残りの行数、今のコマンドの最後の `https`、見つけたコードと URL（プロンプトの印で新しくする） |

**出す出来事**（`ScanEvent`。エミュレータへ渡す出力は、別に `ScanResult.text` で返す）

| 出来事 | いつ |
|---|---|
| `LinkText(text, url)` | OSC 8 の終了（間の見えている文字と URL） |
| `CliOpen(url)` | 合言葉の合う `open` の印 |
| `Prompt` | 合言葉の合う `prompt` の印 |
| `LoginCode(code, url?)` | R6 の条件に合う行 |

## 会話ごとの保存（`terminal_ids`）

`SharedPreferences`（既存。`SharedPreferencesTerminalIdStore`）。

| 鍵 | 値 | 説明 |
|---|---|---|
| `<会話の鍵>` | PTY の番号 | 既存 |
| `<会話の鍵>#browser` | 合言葉 | 準備のコマンドを送った PTY の合言葉（R9）。PTY を忘れる（`put(key, null)`）ときに一緒に消す |
| `<会話の鍵>#dismissed` | 鍵の並び（最大 16 個） | 自分で閉じた依頼の `key` |
