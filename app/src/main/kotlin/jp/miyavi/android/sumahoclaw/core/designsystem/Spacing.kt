package jp.miyavi.android.sumahoclaw.core.designsystem

import androidx.compose.ui.unit.dp

/** 余白は 4dp グリッドのこの定数だけを使う（AGENTS.md 2.4）。 */
object Spacing {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** 余白以外の決まった寸法。 */
object Dimens {
    /** 利用者の吹き出しの左の余分な空き（会話の余白 16dp に足して画面の端から 42dp。4dp の格子の例外。マスター指定 2026-12-07）。 */
    val userBubbleStartInset = 26.dp
    /** 応答の吹き出しの右上の角の丸み（ほかの角は shapes.large。マスター指定 2026-12-07）。 */
    val assistantBubbleTopEndCorner = 40.dp
    /** 角丸の面でまとめた項目（自動化の一覧）どうしのあいだ（Expressive の項目のまとめ方。4dp の格子の例外。マスター指定 2026-12-08）。 */
    val segmentedItemGap = 2.dp
    val minTouchTarget = 48.dp
    /** M3 の 2 行の一覧の最低の高さ。 */
    val listItemTwoLine = 64.dp
    /** ヘッダ行とチップのタップ領域（AGENTS.md 2.4 の例外）。 */
    val compactTouchTarget = 32.dp
    val maxReadingWidth = 720.dp
    val sidebarWidth = 320.dp
    val sidebarAppIcon = compactTouchTarget * 1.2f
    val floatingButtonSize = 48.dp
    /** 会話から開いたページのバブルの中のファビコン（M3 のアイコンと同じ大きさ）。 */
    val linkBubbleIcon = 24.dp
    val composerMaxWidth = 720.dp
    /** 入力欄が伸びる上限の行数ぶんの高さ。 */
    val composerMaxHeight = 160.dp
    /** 入力欄を浮かせる影の高さ。 */
    val composerElevation = 6.dp
    /** 会話の中の画像を浮かせる影の高さ。 */
    val imageElevation = 3.dp
    val tabPillHeight = 32.dp
    val unreadDot = 8.dp
    /** サイドパネルの行の「実行中」の小さな回るプログレスと、その線の太さ。 */
    val runningIndicator = 12.dp
    val runningIndicatorStroke = 2.dp
    /** サイドパネルの行の実行中の印（LoadingIndicator。12dp では形の変化が見えないので一回り大きく。行の高さは変えない）。 */
    val runningLoadingIndicator = 18.dp
    val emptyStateIcon = 72.dp
    /** 接続の画面のマスコットの丸。 */
    val onboardingMascot = 96.dp
    val avatar = 24.dp
    /** 重ねた顔どうしの間を切る縁（会話の背景の色。自動化の持ち主の顔とジョブのアイコン）。 */
    val avatarStackGap = 2.dp
    /** キャラクターの大きいアイコン（avatar の 2 倍）。サイドパネルのタブと会話の応答で使う。 */
    val avatarLarge = 48.dp
    /** 細い線（作業中の顔を囲むアメーバの外周の枠）。 */
    val hairline = 1.dp
    /** 作業中の顔のアメーバを、デザイン資料の寸法より外へ広げる幅（マスター指定 2026-11-26）。 */
    val amoebaReach = 1.dp
    /** M3 の一覧の先頭の丸（40dp）。 */
    val listLeading = 40.dp
    /** 応答の下の操作（返信・コピー）の小さめのアイコン。 */
    val smallIcon = 18.dp
    /** 見出しの横の小さな操作のアイコン（サイドパネルのエージェント名の横の編集。標準の 24dp より一回り小さい）。 */
    val inlineActionIcon = 20.dp
    /** 設定のメニューの最大幅。 */
    val settingMenuMaxWidth = 320.dp
    /** 設定のメニューの最大の高さ（超えるとメニューの中でスクロール）。 */
    val settingMenuMaxHeight = 320.dp
    /** 入力欄のモデルのピルの右端のエフォートのゲージの幅（下が平らな半円。高さは半径＋線の太さ。線は Hugeicons より太い 2.5dp。マスター指定 2026-12-02）。 */
    val effortGauge = 20.dp
    /** 入力欄のモデルのピルの見た目の高さ（ゲージ 20dp の上下に 6dp。押せる範囲は Surface が 48dp に広げる）。 */
    val modelPillHeight = 32.dp
    val effortGaugeStroke = 2.5.dp
    val usageBarHeight = 8.dp
    /** 添付画像を読み込むあいだの面の大きさ。 */
    val imagePlaceholder = 160.dp
    /** 会話の中の画像のプレビューの最大の辺。 */
    val messageImageMax = 240.dp
    /** 会話の中の PDF・HTML の添付の縮小の高さ（行の上に載せる。マスター指定 2026-12-12）。 */
    val documentThumb = 150.dp
    /** 入力欄の中の添付のサムネイル。 */
    val attachmentThumbnail = 64.dp
    /** Markdown の表の列の最低幅（列を縮めてもこれを割るなら、表を横にスクロール）。 */
    val tableColumnMinWidth = 72.dp
    /** Markdown の表の列の幅の上限（長いセルはこの幅で折り返す）。 */
    val tableColumnMaxWidth = 280.dp
    /** Markdown のチェックリストの丸い印。 */
    val taskCheck = 20.dp
    /** チェックリストの印の中のチェック。 */
    val taskCheckIcon = 14.dp
    /** チェックリストの未完の印の輪の太さ。 */
    val taskCheckBorder = 1.5.dp
    /** Markdown の引用の左の縦の線の太さ。 */
    val quoteBar = 4.dp
    /** ダイアログの最大幅（M3 の基本のダイアログ）。 */
    val dialogMaxWidth = 560.dp
    /** サイドパネルの行のブランチ名の最大幅（名前を押しつぶさない）。 */
    val branchLabelMaxWidth = 140.dp
    /** 絵文字 1 文字の入力欄の幅。 */
    val emojiField = 72.dp
    /** 添付を外す × の丸と、その中のアイコン。 */
    val attachmentRemove = 24.dp
    val attachmentRemoveIcon = 16.dp
    /** 複数の画像を 1 行に並べるときのサムネイルの高さ。 */
    val messageImageRowHeight = 160.dp
    /** 入力欄のモデルのピルの最大幅（長いモデル名は省略記号）。 */
    val modelPillMaxWidth = 200.dp
    /** 会話の右上のピルの文字（エージェント名とセッション名）の最大幅。超えた分は右端を溶かして切る。 */
    val sessionPillTextMaxWidth = 200.dp
    /** 会話の右上のピルの顔（マスター指定 2026-12-07。以前はサイドパネルのアプリのアイコンと同じ 38.4dp）。 */
    val sessionPillFace = 48.dp
    /** 返信先の元の発言の小さな吹き出しの顔（名前の行の高さに合わせる）。 */
    val replySourceFace = 16.dp
    /** 応答の下の操作（コピー・返信・リアクション）の押せる範囲を重ねる幅。48dp の範囲どうしを重ね、18dp のアイコンの間を 14dp にする。 */
    val footerActionOverlap = 16.dp
    /** サイドパネルの下の使用枠の線 1 本の太さ（5時間と1週間の 2 本をくっつけて 8dp。マスター指定 2026-12-11）。 */
    val panelUsageLine = 4.dp
    /** サイドパネルの下の使用枠の、プロバイダのアイコン（線の行に合わせて小さめ）。 */
    val panelUsageIcon = 16.dp
    /** 入力欄の上に出すスラッシュコマンドの候補の最大の高さ（超えると候補の中でスクロール）。 */
    val slashMenuMaxHeight = 280.dp
    /** 聞き取り中の声の波形の高さ・線の太さ・間隔。 */
    val voiceWaveHeight = 32.dp
    val voiceWaveBar = 3.dp
    val voiceWaveGap = 3.dp
    /** 高速スクロールバーのつまみ（ふだん / つかんだとき）と長さ。 */
    val scrollbarThin = 4.dp
    val scrollbarThick = 8.dp
    val scrollbarThumbLength = 48.dp
    /** カスタムの色のスライダーの最大の高さ（超えると中でスクロール）。 */
    val colorControlsMaxHeight = 240.dp
    /** フォルダ選択の一覧の最大の高さ（超えると中でスクロール）。 */
    val folderBrowserMaxHeight = 420.dp
    /** 使用量の帯の、使った所の下の縁の線の太さ。 */
    val usageMeterEdge = 4.dp
    /** 5時間・週間の液面の帯の、先端の波の振れ幅（いつも）と、揺れたときに足す振れ幅。境目の色が混ざる幅（片側）。先端の手前のハイライトの幅。 */
    val usageLiquidWave = 2.dp
    val usageLiquidSlosh = 4.dp
    val usageLiquidBlend = 6.dp
    val usageLiquidRim = 6.dp
    /** 5時間と週間の液の先端を丸くつなぐ高さ（片側）。 */
    val usageLiquidJoin = 10.dp
    /** 絵で選ぶ切り替えのボタンの高さ（バーチャルオフィスのキャラクター。spec 009）。 */
    val imageChoiceHeight = 72.dp
    /** サイドパネルの頭の看板の高さ（ステータスバーの下から）。 */
    val agentHeroHeight = 180.dp
    /** バーチャルオフィスの看板の下端を背景へ溶かす高さ（部屋を広く残すため、顔の看板より短い）。 */
    val officeFadeHeight = 64.dp
    /** Gateway につながっていないときに会話の画面の真ん中に出すマスコットの大きさ。 */
    val offlineMascot = 96.dp
    /** Git の履歴のグラフの 1 列の幅・コミットの点の半径・線の太さ。 */
    val gitGraphLane = 16.dp
    val gitGraphNode = 4.dp
    val gitGraphStroke = 2.dp
    /** 会話の右上のピルの 2 段の間の線の太さ（1dp では丸めた両端が見えず、2dp では太いので 1.5dp。マスター指定 2026-12-01）。 */
    val pillDivider = 1.5.dp
}

/** 使えない（Gateway につながっていないなど）部品の不透明度（AGENTS.md 2.2 の無効・折りたたみ 0.6）。 */
const val DisabledAlpha = 0.6f
