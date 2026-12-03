# Implementation Plan: ターミナルのブラウザ連携

**Branch**: `010-terminal-browser-links`（main で進める） | **Date**: 2026-12-03 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/010-terminal-browser-links/spec.md`

## Summary

外出先で CLI のログイン（GitHub・Claude・ChatGPT・Cloudflare・Antigravity）が切れたとき、スマホのターミナルだけで通せるようにする。今回は US1・US2 を作り、US3（localhost への戻り）は保留にする（research R1）。

- **URL を押す（US1）**: ターミナルの本文を押した位置の URL を、折り返しをまたいで見つけ、端末のブラウザ（別のタスク）で開く。OSC 8 で文字に埋め込まれた URL は、出力をエミュレータに渡す前に読んで範囲を覚える（Termux v0.118.3 は OSC 8 を扱わない）
- **コードの帯（US1）**: 出力からログインのコード（手がかりの語 ＋ `XXXX-XXXX` の形）を見つけたら、本文の上に閉じないガラスの帯を出す。コピー・ブラウザで開く・URL をコピー
- **CLI が開こうとした URL（US2）**: 新しく開いたシェルに準備のコマンドを打ち込み、`BROWSER` を小さなスクリプトに向ける。スクリプトは合言葉付きのアプリの印（OSC 7770）を端末に書く。`bash`・`zsh` では、プロンプトの前にも印を書かせ、コマンドが終わったら帯を閉じる
- **B 型（コードを貼る）**: 新しい部品は足さない。URL を押して開き、ブラウザに出たコードを既存の貼り付けで入れる

調査は [research.md](./research.md)、型は [data-model.md](./data-model.md)、決まりは [contracts/terminal-markers.md](./contracts/terminal-markers.md)・[contracts/terminal-browser-ui.md](./contracts/terminal-browser-ui.md)、確かめ方は [quickstart.md](./quickstart.md)。

## Technical Context

**Language/Version**: Kotlin 2.4.21、JVM 21（001〜009 と同じ）

**Primary Dependencies**: 既存だけ（Compose・M3 Expressive・Haze・Termux `terminal-view` v0.118.3）。依存は足さない

**Storage**: 既存の `SharedPreferences`（`terminal_ids`）に、会話ごとの合言葉と閉じた帯の鍵を足す。Room は使わない

**Testing**: JUnit 4。印・スキャナ・URL・コードの見つけ方は純粋な関数で、ViewModel の帯の出し入れは Android に頼らない `TerminalBrowserState` に分けて確かめる。準備のコマンドは `/bin/sh`・`bash` があるときだけ本物のシェルで流す。実機は quickstart の Q1〜Q10

**Target Platform**: Android 13（API 33）以上。ホストは Linux（POSIX のシェル）

**Project Type**: mobile-app（単一の `app` モジュール）

**Performance Goals**: CLI が開こうとしてから帯が出るまで 1 秒以内（SC-003）。出力の読み取りは受け取ったコルーチンで行い、メインスレッドにはエミュレータへの追加だけを渡す。大量の出力（`cat` で数 MB）でも今より目に見えて遅くならない

**Constraints**: Gateway の API を足さない（`terminal.open` は環境変数を受け取らない。2026.11.13 で確認）。Termux の部品は改造しない。アプリの印以外の出力は 1 バイトも変えずにエミュレータへ渡す。コード・URL をログに出さない

**Scale/Scope**: 新しいファイル 6 つ前後（印・スキャナ・URL の見つけ方・コードの見つけ方・帯の部品・ブラウザを開く口）＋ `TerminalViewModel`・`TerminalScreen`・`TerminalRepository` の変更。ストーリー 2 本、要件 FR-001〜008（＋ 004a・004b）

## Constitution Check

| 原則 | 判定 | 根拠 |
|---|---|---|
| I. 動きの心地よさ | 適合 | 帯の出入りは `expandEnter()` / `shrinkExit()`（ばね）。出力の解析は描画と重ねず、受け取ったコルーチンで行う（R5）。押してからブラウザを開くまでに重い処理を置かない（論理行は最大 32 行） |
| II. AGENTS.md | 適合 | 帯は画面の上に浮く面なのでガラス（`GlassPanel`、`NOTICE_OPACITY`）。シート・ダイアログ・Snackbar を使わない理由は spec の Clarification。色・文字・余白はトークンだけ。アイコンは既存の Hugeicons（`ic_huge_close`）。文言は `strings.xml` と訳 |
| III. Gateway が唯一の正 | 適合 | 帯は出力から作り、保存しない（R9）。Gateway の API・設定に触れない。`terminal.open` の引数は 2026.11.13 の実装で確かめた |
| IV. 安全 | 適合 | 合言葉の合う印だけを受け付け、勝手には開かない（FR-007・008）。開くのは `http`・`https` だけ。コードはクリップボードに機密の印を付けて置く。コード・URL をログに出さない。アプリの権限を足さない |
| V. 状態を失わない | 適合 | 帯は回転を越えて ViewModel が持ち、プロセスが作り直されたらつなぎ直しの `buffer` から作り直す。閉じた帯だけを保存する（R9） |
| VI. 簡潔さ | 適合 | 依存を足さない。Termux を改造せず、外側で読む。US3（待ち受け・常駐の通知・中継）は避けられるので保留 |
| VII. 持ち歩く道具 | 適合 | 外出先でトークンが切れたときの逃げ道。Gateway 側のブラウザ・アプリ内ブラウザ・認証情報の保存は範囲外（spec の Assumptions） |

設計後の再確認: 変わらず。シェルに打ち込む準備のコマンドは利用者の PTY の環境を変える（`BROWSER`・`PROMPT_COMMAND`）。そのシェルの中だけで、設定ファイルには触れないので FR-006 の範囲に収まる。

## Project Structure

### Documentation (this feature)

```text
specs/010-terminal-browser-links/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── terminal-markers.md
│   └── terminal-browser-ui.md
├── checklists/requirements.md
└── tasks.md
```

### Source Code (repository root)

```text
app/src/main/kotlin/jp/miyavi/android/sumahoclaw/
├── core/data/
│   ├── TerminalRepository.kt        # 準備のコマンド、合言葉・閉じた帯の保存（TerminalIdStore を広げる）
│   └── TerminalBrowserHook.kt       # 新規: 合言葉・準備のコマンド・アプリの印の読み取り（純粋な関数）
└── feature/terminal/
    ├── TerminalOutputScanner.kt     # 新規: 出力の読み取りの段（印・OSC 8・色を除いた行）
    ├── LoginCodeFinder.kt           # 新規: ログインのコード（R6）
    ├── TerminalUrlFinder.kt         # 新規: 押した位置の URL と OSC 8 の文字
    ├── TerminalBrowserState.kt      # 新規: 帯の出し入れ・OSC 8 の文字・閉じた鍵（Android に頼らない）
    ├── TerminalBrowserBar.kt        # 新規: 帯（ガラス）と、押した行を折り返しとつなぐ処理
    ├── BrowserLauncher.kt           # 新規: ACTION_VIEW で開く・コピー
    ├── TerminalViewModel.kt         # 読み取りの段と帯の状態をつなぐ、準備のコマンドを送る
    └── TerminalScreen.kt            # 押した位置の URL、帯の配置

app/src/test/kotlin/jp/miyavi/android/sumahoclaw/
├── core/data/TerminalBrowserHookTest.kt
└── feature/terminal/
    ├── TerminalOutputScannerTest.kt
    ├── LoginCodeFinderTest.kt
    ├── TerminalUrlFinderTest.kt
    └── TerminalBrowserStateTest.kt
```

**Structure Decision**: 既存のターミナルの縦の切り口（`TerminalScreen` → `TerminalViewModel` → `TerminalRepository`）の中に足す。読み取り・見つけ方は Android に頼らない純粋な Kotlin にして単体テストで確かめる（原則 VI・憲章の単体テスト）。

## Complexity Tracking

違反なし。
