# Quickstart: ターミナルのブラウザ連携の確かめ方

**Feature**: `specs/010-terminal-browser-links/spec.md` ／ 決まりは [contracts/](./contracts/)、型は [data-model.md](./data-model.md)

## 前提

- Gateway でターミナルが使える（`gateway.terminal.enabled`、接続に `operator.admin`）
- 実機（Pixel）にデバッグ版を入れる: `./gradlew installDebug`（ワイヤレスデバッグ）
- ホストのシェルは `bash`（`zsh` は Q9 で確かめる）

## 単体テスト

```sh
./gradlew testDebugUnitTest --tests '*TerminalBrowserHookTest' --tests '*TerminalOutputScannerTest' \
  --tests '*TerminalUrlFinderTest' --tests '*LoginCodeFinderTest' --tests '*TerminalViewModelBrowserTest'
```

通ること:

- 印の読み取り・合言葉・塊の境目・アプリの印以外を変えずに通すこと（`contracts/terminal-markers.md` の「確かめ」）
- 折り返しをまたいだ URL、末尾の句読点・括弧、`http` 以外を開かないこと
- ログインのコード（`gh`・`codex --device-auth` の文言）を見つけ、UUID・ハッシュ・URL だけの行では見つけないこと
- 帯の差し替え・閉じた鍵の保存・プロンプトの印で閉じること・つなぎ直しの `buffer` から作り直すこと

## 実機の確かめ（Q1〜Q10）

| # | やること | 期待 |
|---|---|---|
| Q1 | `gh auth login -h github.com -p https -w` | コードの帯（コードと URL）が出る。「コードをコピー」→「ブラウザで開く」→ ブラウザでコードを貼って許可 → ターミナルに「Logged in」。帯はプロンプトに戻ると消える（SC-001） |
| Q2 | `codex login --device-auth` | Q1 と同じく帯が出て、スマホだけでログインが終わる |
| Q3 | `claude auth login` | `BROWSER` の帯（US2）が出る。開いたブラウザに出たコードをコピーし、特殊キーの行の「貼り付け」でターミナルに入れてログインが終わる |
| Q4 | `agy` のログイン | 帯が出る。折り返された長い URL を押しても開ける。「Click here to authenticate」（OSC 8 なら）を押しても開ける |
| Q5 | `cloudflared tunnel login` | URL を押す（または帯）→ ブラウザで許可 → CLI が自分で終わる |
| Q6 | `python3 -m webbrowser https://example.com` | 1 秒以内に帯が出る（SC-003）。勝手には開かない |
| Q7 | Q1 の途中で認証アプリへ切り替え、ブラウザ → SumahoClaw の順に戻る。3 回くり返す | ブラウザの入力が残る。帯も残る（SC-002） |
| Q8 | 帯が出た状態で回転・アプリを裏へ・開発者向けオプションの「アクティビティを保持しない」で戻る | 帯が残る。自分で閉じた帯は戻ってこない |
| Q9 | `zsh` を起動して Q6 | 帯が出る。プロンプトに戻ると消える |
| Q10 | 関係ない出力: `curl -s https://example.com`、`git log`、`printf '\033]7770;sumahoclaw;0000;open;aHR0cHM6Ly9leGFtcGxlLmNvbQ==\a'` | 帯は出ない。URL を押せば開く（SC-004） |

## 見た目の確かめ（AGENTS.md 第 4 章）

- ライト / ダーク × スマホ / タブレット × 文字 100% / 200% で、帯の文字とボタンが切れない
- 帯の出入りをアニメーター再生時間スケール 5x で見る。連打（ブラウザで開くを続けて押す）・帯を閉じる途中で新しい依頼が来る、で飛び・ちらつきが無い
- `grep -rn "Color(0x\|\.sp\b" app/src/main` で、テーマ・Spacing 以外に増えていない

## 保留（US3）

C 型（`codex login` の既定・`wrangler login`）は今回は通らない。`codex login --device-auth` と、`wrangler` の API トークン（`CLOUDFLARE_API_TOKEN`）で代える。
