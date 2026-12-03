# Data Model: ターミナルのブラウザ連携

**Feature**: `specs/010-terminal-browser-links/spec.md` ／ 調査は [research.md](./research.md)

どれもアプリの中だけの型で、Gateway には何も足さない（FR-012 の Gateway の API を足さない方針と同じ）。US3 の「戻りの待ち受け」は保留なので、ここには書かない。

## ブラウザの依頼（`BrowserRequest`）

帯に出す 1 件。同時に出すのは 1 件だけで、新しい依頼が来たら差し替える。

| 項目 | 型 | 説明 |
|---|---|---|
| `url` | String? | 開く URL（`http`・`https` だけ。`webUri()` で確かめる）。コードだけの依頼では null |
| `code` | String? | ログインのコード（R6）。無ければ null |
| `source` | `CLI_OPEN` / `LOGIN_CODE` | CLI が開こうとした（US2）／出力からコードを見つけた（US1） |
| `key` | String | 閉じたことを覚える鍵。`url` と `code` の SHA-256 の先頭 16 桁 |
| `openFailed` | Boolean | ブラウザで開けなかった（「開けませんでした」を出す） |

**決まり**

- `url` も `code` も無い依頼は作らない
- 帯は保存しない。消えるのは、自分で閉じる・プロンプトの印（R8）・新しい依頼で差し替え・ターミナルの開き直し（`reopen()`）のとき
- 秘密を外に出さない。`code` も `url` もログに書かない（原則 IV）

**状態の移り変わり**

```text
（無し） ──依頼を見つけた──▶ 出ている ──自分で閉じる──▶ 閉じた（key を覚える）
                              │
                              ├──プロンプトの印 / 開き直し──▶ （無し）
                              └──新しい依頼──▶ 出ている（差し替え）
```

## リンクの範囲（`LinkSpan`。OSC 8）

R4。文字に埋め込まれた URL がどのセルにあるか。

| 項目 | 型 | 説明 |
|---|---|---|
| `startLine` | Long | 始まりの通しの行（出力が始まってからの行。スクロールで変わらない） |
| `startColumn` | Int | 始まりの桁 |
| `endLine` | Long | 終わりの通しの行 |
| `endColumn` | Int | 終わりの桁（含まない） |
| `url` | String | 埋め込まれた URL（`http`・`https` だけ） |

**決まり**: 新しい 256 個まで。端末のリセット・スクロールの消去（`ESC[3J`）・代替の画面との行き来で全部捨てる。画面の行 → 通しの行は `scrolledLines + 画面の行`（`scrolledLines` はスクロールの数の通算。R4）。

## 出力の読み取りの状態（`TerminalOutputScanner`）

R5。ViewModel が 1 つ持つ（回転を越える）。

| 項目 | 型 | 説明 |
|---|---|---|
| `nonce` | String? | 合言葉。無ければアプリの印を読まない（文字として通す） |
| `pending` | StringBuilder | 塊の境目で切れた制御の並び（最長 8 KiB） |
| `recentLines` | 最大 64 行 | 色を除いた最近の行（ログインのコードを探す） |
| `commandStart` | Int | 今のコマンドの出力が始まった `recentLines` の位置（プロンプトの印で新しくする） |

**出す出来事**（`ScanEvent`）

| 出来事 | いつ |
|---|---|
| `Text(data)` | エミュレータへ渡す出力（アプリの印を除いたもの） |
| `LinkStart(url)` / `LinkEnd` | OSC 8 の開始・終了（範囲の記録は ViewModel が、エミュレータへ渡す前後のカーソルで行う） |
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
