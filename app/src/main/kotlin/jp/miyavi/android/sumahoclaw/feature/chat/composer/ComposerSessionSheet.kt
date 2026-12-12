package jp.miyavi.android.sumahoclaw.feature.chat.composer

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import jp.miyavi.android.sumahoclaw.core.data.providerBrand
import jp.miyavi.android.sumahoclaw.core.data.ProviderBrand
import jp.miyavi.android.sumahoclaw.core.data.ContextBreakdown
import jp.miyavi.android.sumahoclaw.core.data.HostStats
import jp.miyavi.android.sumahoclaw.feature.chat.SheetUsageCache
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import jp.miyavi.android.sumahoclaw.core.designsystem.GlassPanel
import androidx.compose.animation.fadeIn
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import jp.miyavi.android.sumahoclaw.core.designsystem.MENU_OPACITY
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.dp
import jp.miyavi.android.sumahoclaw.core.designsystem.UsageWatermarkFamily
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.chrisbanes.haze.HazeState
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import jp.miyavi.android.sumahoclaw.R
import jp.miyavi.android.sumahoclaw.core.data.Agent
import jp.miyavi.android.sumahoclaw.core.data.ModelCatalog
import jp.miyavi.android.sumahoclaw.core.data.ProviderUsage
import jp.miyavi.android.sumahoclaw.core.data.UsageWindow
import jp.miyavi.android.sumahoclaw.core.data.USAGE_STALE_MS
import jp.miyavi.android.sumahoclaw.core.designsystem.DisabledAlpha
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import jp.miyavi.android.sumahoclaw.core.data.SessionSetting
import jp.miyavi.android.sumahoclaw.core.data.SessionSummary
import jp.miyavi.android.sumahoclaw.core.designsystem.AppBottomSheet
import jp.miyavi.android.sumahoclaw.core.designsystem.Dimens
import jp.miyavi.android.sumahoclaw.core.designsystem.Spacing
import jp.miyavi.android.sumahoclaw.core.designsystem.expandEnter
import jp.miyavi.android.sumahoclaw.core.designsystem.sheetFieldColor
import jp.miyavi.android.sumahoclaw.core.designsystem.shrinkExit

/** モデルのボタン（1）に対する、同じ行のエフォートのスライダーの幅の割合。 */
private const val EFFORT_ROW_WEIGHT = 1.25f

/** セッションのシートで、各設定を変えられるか。 */
data class SettingAvailability(val model: Boolean, val effort: Boolean, val permissions: Boolean)

/**
 * 入力欄のモデルのピルから開くシート。「モデル」の節にこのセッションのモデル・エフォート（アイコンで横 1 行）と
 * コンテキストウィンドウ、その下にプロバイダの使用量、最後に「リソース」（Gateway のホストのメモリ・ディスク）。
 * 設定はアイコンを押すと透過効果のメニューで選ぶ。実行権限は入力欄に移した（マスター指定 2026-11-26）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposerSessionSheet(
    hazeState: HazeState,
    agent: Agent?,
    session: SessionSummary?,
    model: String?,
    effort: String?,
    permission: String?,
    draftOptions: Map<SessionSetting, String>,
    availability: SettingAvailability,
    canSelectFull: Boolean,
    loadModels: suspend (String, String?) -> ModelCatalog?,
    loadUsage: suspend () -> List<ProviderUsage>,
    loadContext: suspend () -> ContextBreakdown?,
    loadHostStats: suspend () -> HostStats?,
    /** 前回の値。あれば 1 フレーム目からそれで組む。 */
    cache: SheetUsageCache,
    /** 保存中の設定（その場所で読み込み表示）。 */
    saving: SessionSetting? = null,
    /** 設定ごとの保存できた回数（増えたら一瞬チェック）。 */
    savedTick: (SessionSetting) -> Int = { 0 },
    onSelect: (SessionSetting, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    // 開く動きと重ねない（AGENTS.md 2.8）: 取得と解析はすぐ裏で始め、画面に入れるのはシートが開き切ってから。
    // 1 フレーム目は前回の値で組み（高さを変えない）、届いた値までの差分だけ帯を動かす（マスター指定 2026-11-25）
    // 途中の高さで止めず、中身の高さまで出し切る（上限は AppBottomSheet の高さ。超えたら中だけスクロール。マスター指定 2026-11-25）
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(sheetState) {
        snapshotFlow { sheetState.currentValue != SheetValue.Hidden && sheetState.currentValue == sheetState.targetValue }.first { it }
        opened = true
    }
    suspend fun awaitOpened() = snapshotFlow { opened }.first { it }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val providers by produceState(cache.providers) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            kotlinx.coroutines.coroutineScope {
                launch { cache.providers = loadUsage() }
                cache.providerUpdates.collect { loaded ->
                    awaitOpened()
                    value = loaded
                }
            }
        }
    }
    val breakdown by produceState(cache.breakdown(session?.key)) {
        val loaded = loadContext()
        awaitOpened()
        if (loaded != null || value == null) value = loaded
    }
    // Gateway のホストのメモリとディスク。シートが前に出ているあいだだけ数秒おきに取り直す（モデルのトークンは使わない）。
    // 最初に取れなければ（古い Gateway など）出さない
    val host by produceState<HostLoad>(cache.host?.let(HostLoad::Ready) ?: HostLoad.Loading) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val stats = loadHostStats()
                awaitOpened()
                value = when {
                    stats != null -> HostLoad.Ready(stats)
                    value is HostLoad.Ready -> value
                    else -> HostLoad.Unavailable
                }
                if (value == HostLoad.Unavailable) break
                delay(HOST_REFRESH_MS)
            }
        }
    }
    // モデルの一覧（エフォートの段階もここから）。エフォートのスライダーをシートに直接置くので、開いたらすぐ裏で取る。
    // 1 フレーム目は前回の一覧で組み、届いた一覧はシートが開き切ってから入れる
    val catalog by produceState(cache.catalog(agent?.id, session?.key), agent?.id, session?.key) {
        if (agent == null) return@produceState
        val loaded = loadModels(agent.id, session?.key)
        awaitOpened()
        if (loaded != null) cache.putCatalog(agent.id, session?.key, loaded)
        value = loaded ?: value ?: ModelCatalog(canReset = false)
    }
    var openSetting by remember { mutableStateOf<SessionSetting?>(null) }

    // シートを画面の透かす元にも加える（前面に重ねる）。ポップアップはシートより上の窓に出て、シートと後ろの会話の両方を透かす
    AppBottomSheet(onDismissRequest = onDismiss, hazeState = hazeState, sheetState = sheetState, hazeSourceZIndex = SHEET_HAZE_Z_INDEX) {
        Surface(
            color = sheetFieldColor(),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Spacing.l, vertical = Spacing.s),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(Spacing.l),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                // 「モデル」の節: このセッションのモデル・エフォート。アイコンを横 1 行に並べ、押すとそのボタンを中心に選択肢が出る。
                // コンテキストウィンドウもモデルで上限が決まるので、この節に入れる（マスター指定 2026-11-26）
                SectionTitle(R.string.chat_setting_model)
                // エフォートはモデルのボタンの右に、同じ行でスライダーを直接置く。止めて 1 秒たってから送る（マスター指定 2026-12-02）。
                // 段階の無いモデルでは出さない（推測の選択肢を出さない）。一覧が届いてから出す
                val effortChoices = agent?.let { effortChoices(it, session, draftOptions, catalog) }?.takeIf { it.levels.isNotEmpty() }
                SettingIconRow(
                    showPermissions = false,
                    showEffort = false,
                    trailing = effortChoices?.let { choices ->
                        {
                            // モデルを変えて段階の組が変わったら、スライダーを作り直す（手元の値を持ち越さない）
                            androidx.compose.runtime.key(choices.levels) {
                                EffortSlider(
                                    choices = choices,
                                    // 保存中も動かせる（最後の値は保存が終わってから送る）。モデルの保存中だけは段階が変わるので止める
                                    enabled = availability.effort || saving == SessionSetting.EFFORT,
                                    saving = saving == SessionSetting.EFFORT,
                                    savedTick = savedTick(SessionSetting.EFFORT),
                                    onCommit = { value -> onSelect(SessionSetting.EFFORT, value) },
                                    modifier = Modifier.weight(EFFORT_ROW_WEIGHT),
                                )
                            }
                        }
                    },
                    saving = saving,
                    savedTick = savedTick,
                    agent = agent,
                    session = session,
                    model = model,
                    effort = effort,
                    permission = permission,
                    availability = availability,
                    onOpen = { setting -> openSetting = if (openSetting == setting) null else setting },
                    popup = { setting ->
                        SettingPopup(expanded = openSetting == setting, hazeState = hazeState, onDismiss = { openSetting = null }) {
                            if (agent != null) {
                                SettingOptionsList(
                                    setting = setting,
                                    options = settingOptions(setting, agent, session, draftOptions, canSelectFull, catalog),
                                    onSelect = { value ->
                                        openSetting = null
                                        onSelect(setting, value)
                                    },
                                )
                            }
                        }
                    },
                )
                Usage(session = session, breakdown = breakdown, providers = providers, host = host, collapseEmptyProviders = cache.anyProviderHidden)
            }
        }
    }
}

/**
 * 設定の選択肢のポップアップ。押したボタンの中心にポップアップの中心を合わせ、シートからはみ出して上に重なってよい
 * （画面の端からは出さない）。別の窓なので、外を押すか戻るで閉じる。消える動きを終えてから窓を外す（AGENTS.md 2.8）。
 */
@Composable
private fun SettingPopup(expanded: Boolean, hazeState: HazeState, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val visible = remember { MutableTransitionState(false) }
    LaunchedEffect(expanded) { visible.targetState = expanded }
    if (!expanded && visible.isIdle && !visible.currentState) return
    val density = LocalDensity.current
    val margin = with(density) { Spacing.s.roundToPx() }
    val top = WindowInsets.statusBars.getTop(density) + margin
    val bottom = WindowInsets.navigationBars.getBottom(density) + margin
    // 拡大の起点は、押したボタンの位置（ポップアップは画面の端に寄せるので、ポップアップの中心からだと
    // 押した所とは別の所から出てくるように見えた。マスター指定 2026-11-26）
    val origin = remember { mutableStateOf(androidx.compose.ui.graphics.TransformOrigin.Center) }
    val provider = remember(margin, top, bottom) { CenterOnAnchor(margin, top, bottom, origin) }
    val motion = MaterialTheme.motionScheme
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(motion.defaultEffectsSpec()),
            exit = fadeOut(motion.fastEffectsSpec()),
        ) {
            val scale by transition.animateFloat(
                transitionSpec = { motion.fastSpatialSpec() },
                label = "settingPopupScale",
            ) { state -> if (state == androidx.compose.animation.EnterExitState.Visible) 1f else MENU_START_SCALE }
            GlassPanel(
                hazeState = hazeState,
                fixedOpacity = MENU_OPACITY,
                shape = MaterialTheme.shapes.large as? RoundedCornerShape ?: RoundedCornerShape(Spacing.l),
                modifier = Modifier
                    .graphicsLayer {
                        transformOrigin = origin.value
                        scaleX = scale
                        scaleY = scale
                    }
                    .width(IntrinsicSize.Max).widthIn(max = Dimens.settingMenuMaxWidth),
            ) { content() }
        }
    }
}

/**
 * ボタンの中心にポップアップの中心を合わせ、画面（システムバーの内側）からはみ出す分だけ内側に寄せる。
 * 寄せたあとのポップアップの中での、ボタンの中心の位置を [origin] に書く（拡大の起点）。
 */
private class CenterOnAnchor(
    private val margin: Int,
    private val top: Int,
    private val bottom: Int,
    private val origin: androidx.compose.runtime.MutableState<androidx.compose.ui.graphics.TransformOrigin>,
) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val center = anchorBounds.center
        val x = (center.x - popupContentSize.width / 2)
            .coerceAtMost(windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
        val y = (center.y - popupContentSize.height / 2)
            .coerceAtMost(windowSize.height - popupContentSize.height - bottom).coerceAtLeast(top)
        if (popupContentSize.width > 0 && popupContentSize.height > 0) {
            origin.value = androidx.compose.ui.graphics.TransformOrigin(
                ((center.x - x).toFloat() / popupContentSize.width).coerceIn(0f, 1f),
                ((center.y - y).toFloat() / popupContentSize.height).coerceIn(0f, 1f),
            )
        }
        return IntOffset(x, y)
    }
}

@Composable
private fun Usage(session: SessionSummary?, breakdown: ContextBreakdown?, providers: List<ProviderUsage>?, host: HostLoad, collapseEmptyProviders: Boolean = false) {
    val locale = LocalConfiguration.current.locales[0]
    val percent = remember(locale) { NumberFormat.getPercentInstance(locale) }
    // リセットまでの残りは、シートを開いた時点から数える
    val now = remember(providers) { System.currentTimeMillis() }
    val clock = rememberUsageClock(providers)

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        val fraction = session?.contextFraction
        val used = session?.totalTokens
        val limit = session?.contextTokens
        val contextHigh = contextLevel(fraction) == ContextLevel.HIGH
        // コンテキストウィンドウ（「モデル」の節の続き）。プロバイダの使用枠と同じ帯（マスター指定 2026-11-26）:
        // 上に名前と使った割合、帯の中に「使った量 / 上限」。その下に内訳の行を横幅いっぱいで（文字 200% でも切れないように）
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.chat_context_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (fraction != null) {
                    Text(
                        percent.format(fraction),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (contextHigh) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (fraction != null && limit != null) {
                UsageMeter(
                    fraction = fraction,
                    remaining = used?.let { "${compactTokens(it)} / ${compactTokens(limit)}" },
                    warn = contextHigh,
                )
            }
        }
        if (fraction != null && limit != null) {
            // 届いてから下に開く（高さが一度に変わらないように）
            AnimatedVisibility(breakdown != null, enter = expandEnter(), exit = shrinkExit()) {
                breakdown?.let { ContextRows(it) }
            }
        } else {
            MutedText(stringResource(R.string.chat_usage_unavailable))
        }

        // 設定で消したプロバイダしか無ければ、節ごと出さない（「データなし」も出さない）
        if (!(collapseEmptyProviders && providers?.isEmpty() == true)) SectionTitle(R.string.chat_usage_provider)
        // 取得中も細い読み込みの棒ではなく、帯の形を空のまま先に出す（届いたら同じ形で中身が入る。マスター指定 2026-11-25）
        AnimatedVisibility(providers == null, enter = expandEnter(), exit = shrinkExit()) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                // 届いた後と同じ位置・高さ（アイコンの幅をあけ、2 段の帯）
                Spacer(Modifier.width(Spacing.l + Spacing.xs + Spacing.m - Spacing.s))
                val pending = MeterHalf(0f, stringResource(R.string.host_value_pending), stringResource(R.string.host_value_pending), "")
                DualUsageMeter(top = pending, bottom = pending, group = null, modifier = Modifier.weight(1f))
            }
        }
        if (providers != null && providers.isEmpty() && !collapseEmptyProviders) MutedText(stringResource(R.string.chat_usage_unavailable))
        AnimatedVisibility(!providers.isNullOrEmpty(), enter = expandEnter(), exit = shrinkExit()) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
        providers?.forEach { provider -> key(provider.name, provider.ids) {
            val brand = providerBrand(provider.ids, provider.name)
            // 2 時間以上前の値（取れなかったときに残した前回の値）は薄く出す（マスター指定 2026-12-12）
            val staleAlpha = staleUsageAlpha(provider.isStale(clock))
            val fade = Modifier.graphicsLayer { alpha = staleAlpha.value }
            val name = when (brand) {
                ProviderBrand.OPENAI -> "ChatGPT"
                ProviderBrand.CLAUDE -> "Claude"
                else -> provider.name
            }
            // 見出しの行は置かず、プロバイダのアイコンを帯の左に置く（高さを抑える。マスター指定 2026-12-01）。
            // 名前（とプラン）は読み上げで伝える。アイコンの無いプロバイダだけ、名前の行を帯の上に残す
            // 5時間と週間の組は 1 本の帯にまとめ、上半分を 5時間・下半分を週間で塗る（試作。マスター指定 2026-12-02）
            val (pairs, singles) = remember(provider.windows) { pairWindows(provider.windows) }
            val meters: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    pairs.forEach { (short, long) ->
                        DualUsageMeter(
                            top = meterHalf(short, percent, now),
                            bottom = meterHalf(long, percent, now),
                            group = short.group,
                        )
                    }
                    // 組にならない枠（1日など）は、これまでどおり 2 つずつ横に並べる（マスター指定 2026-11-24）
                    singles.chunked(METERS_PER_ROW).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                            row.forEach { window ->
                                // 枠の名前は透かし（5H・7D）。透かしの無い枠だけ、名前を割合の横に文字で出す
                                val watermark = windowWatermark(window.label)
                                val name = windowLabel(window.label)
                                UsageMeter(
                                    fraction = window.usedFraction,
                                    // 組のあるプロバイダ（Antigravity）は割合の横に組の名前（Gemini・Claude/GPT）
                                    group = listOfNotNull(window.group, name.takeIf { watermark == null }).joinToString(" ").ifEmpty { null },
                                    // まだ使っていない枠はリセットの時刻が無い
                                    remaining = window.resetAt?.let { remainingText(it - now) }
                                        ?: stringResource(R.string.usage_unused).takeIf { window.usedFraction == 0f },
                                    percent = percent.format(window.usedFraction),
                                    watermark = watermark,
                                    windowName = name,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            // 端数の枠も同じ幅にそろえる
                            repeat(METERS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (brand != null) {
                // アイコンは枠の行がいくつあっても、全体の上下の中央に（マスター指定 2026-12-01）
                Row(fade, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                    Icon(
                        painterResource(brand.icon()),
                        contentDescription = listOfNotNull(
                            name, provider.plan,
                            stringResource(R.string.chat_usage_stale).takeIf { provider.isStale(clock) },
                        ).joinToString(" "),
                        modifier = Modifier.size(Spacing.l + Spacing.xs),
                    )
                    meters(Modifier.weight(1f))
                }
            } else {
                Column(fade, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                        Text(name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        provider.plan?.let { plan ->
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainer) {
                                Text(plan, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = Spacing.s, vertical = Spacing.xs / 2))
                            }
                        }
                    }
                    meters(Modifier)
                }
            }
        } }
        }
        }
        // プロバイダの使用枠の下に（マスター指定 2026-11-26）
        // リソース: Gateway のホストのメモリとディスク。取れない Gateway（古いものなど）では節ごと出さない。
        // 形はプロバイダの使用枠と同じ（上に名前と使った割合、帯の中に「使った量 / 全体」。マスター指定 2026-11-25）
        if (host !is HostLoad.Unavailable) {
            val ready = (host as? HostLoad.Ready)?.stats
            SectionTitle(R.string.chat_resources_title)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Meter(
                    title = R.string.host_memory_title,
                    fraction = ready?.memoryUsedFraction,
                    amount = ready?.let { usedOfTotal(it.memoryTotalBytes - it.memoryFreeBytes, it.memoryTotalBytes, alwaysDecimal = true) },
                    warn = ready != null && ready.memoryUsedFraction >= HOST_HIGH,
                    modifier = Modifier.weight(1f),
                )
                Meter(
                    title = R.string.host_disk_title,
                    fraction = ready?.diskUsedFraction,
                    amount = ready?.let { usedOfTotal(it.diskTotalBytes - it.diskAvailableBytes, it.diskTotalBytes) },
                    warn = ready != null && ready.diskUsedFraction >= HOST_HIGH,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = Spacing.s).semantics { heading() },
    )
}

/** 内訳の 5 つの区分。 */
private enum class ContextPart(val label: Int) {
    MESSAGES(R.string.context_part_messages),
    FILES(R.string.context_part_files),
    TOOLS(R.string.context_part_tools),
    SKILLS(R.string.context_part_skills),
    SYSTEM(R.string.context_part_system),
}

private fun ContextBreakdown.parts(): List<Pair<ContextPart, Long?>> = listOf(
    ContextPart.MESSAGES to messages,
    ContextPart.FILES to files,
    ContextPart.TOOLS to tools,
    ContextPart.SKILLS to skills,
    ContextPart.SYSTEM to system,
)

/** 内訳の行（区分名・見積もりのトークン数）。帯は 1 本にまとめたので、色の四角は付けない。 */
@Composable
private fun ContextRows(breakdown: ContextBreakdown) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        breakdown.parts().forEach { (part, tokens) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                Text(stringResource(part.label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(
                    tokens?.let { "~${compactTokens(it)}" } ?: stringResource(R.string.chat_usage_unknown),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** ホストの数字の取り込みの状態。 */
private sealed interface HostLoad {
    data object Loading : HostLoad
    data object Unavailable : HostLoad
    data class Ready(val stats: HostStats) : HostLoad
}

/** シートを開いているあいだにホストの数字を取り直す間隔（マスター指定 2026-11-25）。 */
private const val HOST_REFRESH_MS = 5_000L
/** メモリ・ディスクの使用の割合がこれ以上なら警告の色にする。 */
private const val HOST_HIGH = 0.9f

/** 3 等分の 1 つ。プロバイダの使用枠と同じ帯（上に名前、帯の中に量）。取得中は量を「—」。 */
@Composable
private fun Meter(title: Int, fraction: Float?, amount: String?, warn: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        // 割合は出さない（帯の長さで分かる。マスター指定 2026-11-25）
        Text(stringResource(title), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        UsageMeter(fraction = fraction ?: 0f, remaining = amount ?: stringResource(R.string.host_value_pending), warn = warn)
    }
}

/**
 * 「9.5 / 15 GiB」「512 MiB / 15 GiB」。使った量と全体を、帯の幅に収まるよう単位を 1 つにまとめて出す
 * （1024 単位なので単位も GiB・MiB。10 未満だけ小数 1 桁。マスター指定 2026-11-25）。
 * [alwaysDecimal] なら GiB は 10 以上でも小数 1 桁（メモリの「12.8 / 15.5 GiB」。マスター指定 2026-11-30）。
 */
@Composable
private fun usedOfTotal(used: Long, total: Long, alwaysDecimal: Boolean = false): String {
    val locale = LocalConfiguration.current.locales[0]
    fun parts(bytes: Long): Pair<String, Int> {
        val gib = bytes / BYTES_PER_GIB
        val (number, unit) = if (gib >= 1) gib to R.string.host_bytes_gb else bytes / BYTES_PER_MIB to R.string.host_bytes_mb
        val digits = if (number < 10 || (alwaysDecimal && unit == R.string.host_bytes_gb)) 1 else 0
        // 10 未満は小数 1 桁を必ず出す（5 と 5.1 で桁が揺れないように。マスター指定 2026-11-25）
        val format = NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = digits; maximumFractionDigits = digits }
        return format.format(number) to unit
    }
    val (usedNumber, usedUnit) = parts(used.coerceAtLeast(0))
    val (totalNumber, totalUnit) = parts(total)
    val totalText = stringResource(totalUnit, totalNumber)
    return if (usedUnit == totalUnit) stringResource(R.string.host_amount, usedNumber, totalText)
    else stringResource(R.string.host_amount, stringResource(usedUnit, usedNumber), totalText)
}

private const val BYTES_PER_GIB = 1024.0 * 1024 * 1024
private const val BYTES_PER_MIB = 1024.0 * 1024

/** 「46.6k」「1.2M」「797」。 */
private fun compactTokens(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0).replace(".0M", "M")
    n >= 1_000 -> "%.1fk".format(n / 1_000.0).replace(".0k", "k")
    else -> n.toString()
}

internal fun ProviderBrand.icon(): Int = when (this) {
    ProviderBrand.CLAUDE -> R.drawable.ic_huge_brand_claude
    ProviderBrand.OPENAI -> R.drawable.ic_huge_brand_openai
    ProviderBrand.GEMINI -> R.drawable.ic_huge_brand_gemini
    ProviderBrand.DEEPSEEK -> R.drawable.ic_huge_brand_deepseek
    ProviderBrand.GROK -> R.drawable.ic_huge_brand_grok
    ProviderBrand.MISTRAL -> R.drawable.ic_huge_brand_mistral
    ProviderBrand.META -> R.drawable.ic_huge_brand_meta
    ProviderBrand.PERPLEXITY -> R.drawable.ic_huge_brand_perplexity
    ProviderBrand.QWEN -> R.drawable.ic_huge_brand_qwen
    ProviderBrand.ANTIGRAVITY -> R.drawable.ic_brand_antigravity
}

@Composable
private fun MutedText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * 使用量の 1 行。角丸の帯の中を使った割合だけ塗り、その上に文字を重ねる。
 * プロバイダの枠は 1 段目に [percent]（と [group]）、2 段目に [remaining]。[watermark]（5H・7D）は右下に薄く大きく描く透かし。
 * コンテキストウィンドウ・リソースは [remaining] の 1 段だけ。
 * 塗りはテーマの強い色、上限に近い（80% 以上）ときは error のくすみ色。伸びはばねで動く。
 */
@Composable
private fun UsageMeter(
    fraction: Float,
    remaining: String? = null,
    warn: Boolean = contextLevel(fraction) == ContextLevel.HIGH,
    modifier: Modifier = Modifier,
    percent: String? = null,
    group: String? = null,
    watermark: String? = null,
    /** 読み上げで伝える枠の名前（透かしは読み上げない）。 */
    windowName: String? = null,
) {
    val motion = MaterialTheme.motionScheme
    val colors = MaterialTheme.colorScheme
    // 前回の値（シートを開いた時点の値）から、届いた値までの差分だけ動かす。0 からは伸ばさない（マスター指定 2026-11-25）
    val progress = remember { Animatable(fraction.coerceIn(0f, 1f)) }
    LaunchedEffect(fraction) { progress.animateTo(fraction.coerceIn(0f, 1f), motion.defaultSpatialSpec()) }
    // 塗りは文字が読める淡い色、使った所の下の縁にはっきりした強調の色の線を引く（下地との差が分かるように）
    val strong = if (warn) colors.error else colors.primary
    val fill = lerp(strong, colors.surface, METER_FILL_MIX)
    val density = LocalDensity.current
    val edge = with(density) { Dimens.usageMeterEdge.toPx() }
    val shape = MaterialTheme.shapes.medium
    // 枠の名前（5H・7D）を帯の飾りの透かしとして、右下に薄く描く（文字と重なってよい。マスター指定 2026-12-02）。
    // 大きさは帯の高さに比例（文字 15sp・端末の倍率 1.0 で帯 46dp のとき 20sp）、文字の下の線を帯の下の縁の線に接する
    val measurer = rememberTextMeasurer()
    // 塗りは一色の半透明（グラデーションにしない。マスター指定 2026-12-02）
    val watermarkColor = if (warn) colors.error.copy(alpha = WATERMARK_WARN_ALPHA) else colors.onSurface.copy(alpha = WATERMARK_ALPHA)
    // 右端は文字の余白（12dp）より詰めて端に寄せる（角の丸みの内側には収まる。マスター指定 2026-12-02）
    val inset = with(density) { Spacing.s.toPx() }
    val twoLines = percent != null || group != null
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.compactTouchTarget + Spacing.s)
            .clip(shape)
            .background(colors.surfaceContainer)
            .drawWithCache {
                // 透かしの形は大きさと文字が変わったときだけ測り直す（帯の伸びのフレームごとには測らない）
                val mark = watermark?.let { text ->
                    measurer.measure(
                        text,
                        style = TextStyle(
                            fontFamily = UsageWatermarkFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = (size.height * WATERMARK_BAND_RATIO).toSp(),
                            // 字と字のすき間を半分に詰める（マスター指定 2026-12-02）
                            letterSpacing = (-WATERMARK_GAP_EM * (1f - WATERMARK_GAP_SCALE)).em,
                        ),
                    )
                }
                onDrawBehind {
                    val width = size.width * progress.value
                    drawRect(fill, size = size.copy(width = width))
                    drawRect(strong, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - edge), size = androidx.compose.ui.geometry.Size(width, edge))
                    mark?.let {
                        drawText(it, color = watermarkColor, topLeft = androidx.compose.ui.geometry.Offset(size.width - inset - it.size.width, size.height - edge - it.firstBaseline))
                    }
                }
            }
            // 読み上げは「5時間、21%、あと50分」の順に 1 つにまとめる（透かしは読まない）
            .then(
                if (twoLines) Modifier.clearAndSetSemantics {
                    contentDescription = listOfNotNull(windowName, group, percent, remaining).joinToString("、")
                } else Modifier,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 2 段のときは下の縁の線に文字が掛からないよう上下を広めに
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.m, vertical = if (twoLines) Spacing.s else Spacing.xs)) {
            // 1 段目に割合（と組の名前）、2 段目に残り（マスター指定 2026-12-02）。
            // 切らずに出し切る（文字が大きいときは折り返して帯が高くなる）
            if (twoLines) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    percent?.let {
                        Text(it, style = MaterialTheme.typography.labelLarge, color = if (warn) colors.error else colors.onSurface, modifier = Modifier.alignByBaseline())
                    }
                    group?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, modifier = Modifier.alignByBaseline())
                    }
                }
            }
            if (remaining != null) {
                Text(remaining, style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
            }
        }
    }
}

/** リセットまでの残り（あと1日16時間・あと16時間42分・あと42分）。過ぎていれば「まもなく」。 */
@Composable
private fun remainingText(millis: Long): String {
    val (days, hours, minutes) = remainingParts(millis) ?: return stringResource(R.string.usage_reset_soon)
    return when {
        days > 0 -> stringResource(R.string.usage_remaining_days, days, hours)
        hours > 0 -> stringResource(R.string.usage_remaining_hours, hours, minutes)
        else -> stringResource(R.string.usage_remaining_minutes, minutes.coerceAtLeast(1))
    }
}

/** 残りを 日・時間・分 に分ける（分は切り上げ）。過ぎていれば null。 */
internal fun remainingParts(millis: Long): Triple<Long, Long, Long>? {
    if (millis <= 0) return null
    val totalMinutes = (millis + MINUTE_MS - 1) / MINUTE_MS
    return Triple(totalMinutes / (24 * 60), totalMinutes / 60 % 24, totalMinutes % 60)
}

private const val MINUTE_MS = 60_000L

/** 使用量の枠を 1 行に並べる数。 */
private const val METERS_PER_ROW = 2

/** 使用量の塗りで、強調の色を背景に溶かす割合（文字が読める淡さ）。 */
private const val METER_FILL_MIX = 0.78f
/** 透かし（5H・7D）の大きさ（帯の高さに対する割合。帯 46dp で 20sp）・字のすき間・濃さ（一色）（マスター指定 2026-12-02）。 */
private const val WATERMARK_BAND_RATIO = 20f / 46f
/** Jost Medium の「5」「H」「7」「D」の字の左右の余白の合計の平均（0.095em）と、それを何倍にするか。 */
private const val WATERMARK_GAP_EM = 0.095f
private const val WATERMARK_GAP_SCALE = 0.5f
private const val WATERMARK_ALPHA = 0.14f
/** 文字を切り抜く形の刻み。 */
private const val LIQUID_STEPS = 24
/** 先端の上の角の丸みの、半分の高さに対する上限。揺れたときに先端全体が前後する量（揺れの振れ幅に対する割合）。 */
private const val LIQUID_JOIN_MAX = 0.8f
private const val LIQUID_SHIFT = 0.5f
/** 液面の 2 つの波の重みと流れる速さ（ラジアン/秒）。シェーダーに埋め込む。 */
private const val LIQUID_WAVE_1 = 0.7f
private const val LIQUID_WAVE_2 = 0.3f
/** 5時間の上の液面の深さと揺れ（振れ幅に対する割合。ふだんは振れ幅 2dp なので 1.2dp ±0.6dp）。 */
private const val LIQUID_LID_DEPTH = 0.6f
private const val LIQUID_LID_WAVE = 0.3f
/** 5時間の上の液面より上の層を、白へ寄せる割合。 */
private const val LIQUID_CAP_LIGHT = 0.3f
private const val LIQUID_SPEED_1 = 2.4f
private const val LIQUID_SPEED_2 = 1.7f
/** 5時間の液を背景へ寄せる割合（同じテーマ色で、週間と明るさを変える）。 */
private const val LIQUID_FIVE_HOURS_DEPTH = 0.4f
/** これより明るい液の上の文字は暗い字にする。 */
private const val LIQUID_TEXT_LUMINANCE = 0.4f
/** 液の色を error へ寄せ始める割合と、100% のときの寄せる割合。 */
private const val LIQUID_HEAT_START = 0.6f
private const val LIQUID_HEAT_MAX = 0.85f
/**
 * 先端の大きな揺れのばね（よく弾んで 1 秒ほどで止まる）と、揺らすときの速さ（下の液は少しずらす）。
 * 揺れは液の飾りなので、motionScheme より弱い減衰にする（この帯だけの例外。docs/design/screens.md）。
 */
private val LIQUID_SLOSH_SPRING = androidx.compose.animation.core.spring<Float>(
    dampingRatio = 0.2f,
    stiffness = androidx.compose.animation.core.Spring.StiffnessLow,
)
private const val LIQUID_KICK = 14f
private const val LIQUID_KICK_SECOND = -0.7f
private const val WATERMARK_WARN_ALPHA = 0.28f
/** 液面の帯の右端の「5時間 / あと…」の濃さ（割合の文字色に対して）。 */
private const val METER_META_ALPHA = 0.6f

/** 分かる枠の種類。 */
private enum class WindowKind { FIVE_HOURS, WEEK, DAY }

private fun windowKind(label: String): WindowKind? = when (label.trim().lowercase()) {
    "5h", "5 hours", "5-hour" -> WindowKind.FIVE_HOURS
    "week", "weekly", "7d" -> WindowKind.WEEK
    "day", "daily", "24h" -> WindowKind.DAY
    else -> null
}

/** Gateway の窓の名前（5h・Week など）を、分かるものだけ訳す。 */
@Composable
internal fun windowLabel(label: String): String = when (windowKind(label)) {
    WindowKind.FIVE_HOURS -> stringResource(R.string.usage_window_5h)
    WindowKind.WEEK -> stringResource(R.string.usage_window_week)
    WindowKind.DAY -> stringResource(R.string.usage_window_day)
    null -> label
}

/** 透かしの枠の名前（5H・7D・1D）。知らない枠は null（名前を文字で出す）。 */
@Composable
private fun windowWatermark(label: String): String? = when (windowKind(label)) {
    WindowKind.FIVE_HOURS -> stringResource(R.string.usage_watermark_5h)
    WindowKind.WEEK -> stringResource(R.string.usage_watermark_week)
    WindowKind.DAY -> stringResource(R.string.usage_watermark_day)
    null -> null
}

/**
 * 使用枠が古くなったかを決める時刻。古くなる瞬間だけ進める（毎分は再構成しない）。表示したまま 2 時間を過ぎても薄くなる。
 */
@Composable
internal fun rememberUsageClock(providers: List<ProviderUsage>?): Long {
    val clock by produceState(System.currentTimeMillis(), providers) {
        while (true) {
            val now = System.currentTimeMillis()
            value = now
            val next = providers.orEmpty().map { it.fetchedAt + USAGE_STALE_MS }.filter { it > now }.minOrNull() ?: break
            delay(next - now)
        }
    }
    return clock
}

/**
 * 前回の値として信用できないほど古い（2 時間以上前）使用枠の不透明度（無効と同じ 0.6。マスター指定 2026-12-12）。
 * 色・不透明度なので弾ませず、描くときに読む。
 */
@Composable
internal fun staleUsageAlpha(stale: Boolean): State<Float> =
    animateFloatAsState(if (stale) DisabledAlpha else 1f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "usageStaleAlpha")

/**
 * 組（[UsageWindow.group]）ごとに、5時間と週間が 1 つずつそろっていれば 1 本の帯の組にする。
 * 残りの枠（1日・知らない枠・片方しか無い組）は 1 つずつの帯にする。並びは元の順。
 */
internal fun pairWindows(windows: List<UsageWindow>): Pair<List<Pair<UsageWindow, UsageWindow>>, List<UsageWindow>> {
    val pairs = mutableListOf<Pair<UsageWindow, UsageWindow>>()
    val paired = mutableSetOf<UsageWindow>()
    windows.groupBy { it.group }.values.forEach { inGroup ->
        val short = inGroup.singleOrNull { windowKind(it.label) == WindowKind.FIVE_HOURS }
        val long = inGroup.singleOrNull { windowKind(it.label) == WindowKind.WEEK }
        if (short != null && long != null) {
            pairs += short to long
            paired += short
            paired += long
        }
    }
    return pairs to windows.filterNot { it in paired }
}

/** 2 段の帯の半分ぶんの中身。 */
private data class MeterHalf(
    val fraction: Float,
    val percent: String,
    val remaining: String?,
    /** 読み上げで伝える枠の名前。 */
    val name: String,
) {
    val warn: Boolean get() = contextLevel(fraction) == ContextLevel.HIGH
}

@Composable
private fun meterHalf(window: UsageWindow, percent: NumberFormat, now: Long) = MeterHalf(
    fraction = window.usedFraction,
    percent = percent.format(window.usedFraction),
    remaining = window.resetAt?.let { remainingText(it - now) }
        ?: stringResource(R.string.usage_unused).takeIf { window.usedFraction == 0f },
    name = windowLabel(window.label),
)

/**
 * 5時間と週間を 1 本にまとめた「液面」の帯（マスター指定 2026-12-02）。上半分が 5時間、下半分が週間の液体。
 * AGSL のシェーダー（[LIQUID_SHADER]）で描く。
 * - 5時間は primary、週間は primary を背景へ寄せた深い色（同じ色相の明るさ違い）
 * - 上下の境目は流れるノイズでうねり、2 色がグラデーションで混ざり合う（この帯だけのグラデーションの例外）
 * - 先端の波と、液の中を流れる光は、見えているあいだずっと動く（この帯だけのループの例外。アメーバと同じく
 *   端末の「アニメーションを削除」で止め、画面が裏に回ったら止める）
 * - 値が変わって注ぎ終わったときと、帯を押したときは、先端がばねで大きく揺れる
 * - 使った量が [LIQUID_HEAT_START] を超えると、その液の色を error へ少しずつ寄せる
 * - 塗った所に掛かる文字は、先端の波と同じ形で切り抜き、液の上で読める色で重ねる
 */
@Composable
private fun DualUsageMeter(top: MeterHalf, bottom: MeterHalf, group: String?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val still = remember(context) {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val scope = rememberCoroutineScope()
    val topLiquid = rememberLiquid(top.fraction, still)
    val bottomLiquid = rememberLiquid(bottom.fraction, still)
    // 時間は描くときだけ読む（再構成しない）。画面が前にあるあいだだけ進める
    val time = remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (!still) {
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var last = withFrameNanos { it }
                while (true) withFrameNanos { now ->
                    time.floatValue += (now - last) / 1_000_000_000f
                    last = now
                }
            }
        }
    }
    // 5時間は同じテーマ色を背景へ寄せた淡い色、週間は primary（同じテーマ色の明るさ違い。マスター指定 2026-12-02）
    val topColor = lerp(colors.primary, colors.surface, LIQUID_FIVE_HOURS_DEPTH)
    val bottomColor = colors.primary
    val topBack = lerp(topColor, colors.surface, METER_FILL_MIX)
    val bottomBack = lerp(bottomColor, colors.surface, METER_FILL_MIX)
    val error = colors.error
    // 液の上の文字は、液の明るさで暗い字・明るい字を選ぶ（テーマの surface と onSurface のどちらか）
    val darkText = if (colors.onSurface.luminance() < colors.surface.luminance()) colors.onSurface else colors.surface
    val lightText = if (darkText == colors.onSurface) colors.surface else colors.onSurface
    fun textOn(liquid: Color) = if (liquid.luminance() > LIQUID_TEXT_LUMINANCE) darkText else lightText
    val density = LocalDensity.current
    val wave = with(density) { Dimens.usageLiquidWave.toPx() }
    val slosh = with(density) { Dimens.usageLiquidSlosh.toPx() }
    val blend = with(density) { Dimens.usageLiquidBlend.toPx() }
    val rim = with(density) { Dimens.usageLiquidRim.toPx() }
    val shader = remember { android.graphics.RuntimeShader(LIQUID_SHADER) }
    val join = with(density) { Dimens.usageLiquidJoin.toPx() }
    val front = LiquidFront(topLiquid, bottomLiquid, slosh, join)
    Layout(
        content = {
            DualMeterHalf(top, group, front, 0, textOn(lerp(topColor, error, heat(top.fraction))))
            DualMeterHalf(bottom, null, front, 1, textOn(lerp(bottomColor, error, heat(bottom.fraction))))
        },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.compactTouchTarget + Spacing.s)
            .clip(MaterialTheme.shapes.medium)
            // 押すと液が揺れる（飾り。読み上げ・触覚は無し）
            .pointerInput(still) {
                if (!still) detectTapGestures { scope.launch { topLiquid.kick() }; scope.launch { bottomLiquid.kick(LIQUID_KICK_SECOND) } }
            }
            .drawWithCache {
                val brush = ShaderBrush(shader)
                onDrawBehind {
                    val half = size.height / 2
                    val topFill = topLiquid.progress.value
                    val bottomFill = bottomLiquid.progress.value
                    shader.setFloatUniform("size", size.width, size.height)
                    shader.setFloatUniform("time", time.floatValue)
                    val topFront = front.frontOf(topLiquid, size.width)
                    val bottomFront = front.frontOf(bottomLiquid, size.width)
                    shader.setFloatUniform("topFill", topFront)
                    shader.setFloatUniform("bottomFill", bottomFront)
                    shader.setFloatUniform("topR", front.radius(topFront, half))
                    shader.setFloatUniform("bottomR", front.radius(bottomFront, half))
                    // 液面の上下の波は、揺れたときに大きくなる
                    shader.setFloatUniform("surfAmp", wave + slosh * kotlin.math.abs(bottomLiquid.slosh.value))
                    // 5時間の液の上の液面（帯の上の縁の少し下）も、5時間の液の揺れで大きくなる
                    shader.setFloatUniform("topAmp", wave + slosh * kotlin.math.abs(topLiquid.slosh.value))
                    shader.setFloatUniform("blend", blend)
                    shader.setFloatUniform("rim", rim)
                    shader.setFloatUniform("halfH", half)
                    // 熱は描くときに読む（注いでいる途中から色が変わっていく）
                    shader.setColorUniform("topColor", lerp(topColor, error, heat(topFill)).toArgb())
                    shader.setColorUniform("bottomColor", lerp(bottomColor, error, heat(bottomFill)).toArgb())
                    shader.setColorUniform("topBack", topBack.toArgb())
                    shader.setColorUniform("bottomBack", bottomBack.toArgb())
                    drawRect(brush)
                }
            }
            // 読み上げは「Gemini、5時間、21%、あと50分、1週間、40%、あと2日3時間」
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(group, top.name, top.percent, top.remaining, bottom.name, bottom.percent, bottom.remaining)
                    .filter { it.isNotEmpty() }.joinToString("、")
            },
    ) { measurables, constraints ->
        // 上下の半分は必ず同じ高さ（境目が帯のちょうど真ん中）。文字が大きく折り返したら、高いほうに合わせる
        val rowHeight = maxOf(measurables.maxOf { it.minIntrinsicHeight(constraints.maxWidth) }, (constraints.minHeight + 1) / 2)
        val placeables = measurables.map { it.measure(Constraints.fixed(constraints.maxWidth, rowHeight)) }
        layout(constraints.maxWidth, rowHeight * 2) {
            placeables.forEachIndexed { i, p -> p.place(0, i * rowHeight) }
        }
    }
}

/** 液の 1 本ぶんの動き（塗りの割合と、先端の大きな揺れ）。 */
private class Liquid(initial: Float, private val still: Boolean) {
    val progress = Animatable(initial)
    /** 先端の大きな揺れ。0 を中心にばねで振れて止まる（-1〜1 くらい）。 */
    val slosh = Animatable(0f)

    suspend fun kick(strength: Float = 1f) {
        if (still) return
        slosh.animateTo(0f, LIQUID_SLOSH_SPRING, initialVelocity = slosh.velocity + LIQUID_KICK * strength)
    }
}

@Composable
private fun rememberLiquid(fraction: Float, still: Boolean): Liquid {
    val motion = MaterialTheme.motionScheme
    val liquid = remember { Liquid(fraction.coerceIn(0f, 1f), still) }
    LaunchedEffect(fraction) {
        val target = fraction.coerceIn(0f, 1f)
        if (liquid.progress.value == target) return@LaunchedEffect
        // 前の値から注ぎ、止まった瞬間に先端が大きく揺れる（最初の表示では注がない）
        liquid.progress.animateTo(target, motion.defaultSpatialSpec())
        liquid.kick()
    }
    return liquid
}

/**
 * 液の先端の形（重力のある液。マスター指定 2026-12-02）。先端は縦にまっすぐで、上の角だけを [join] の半径で丸める
 * （水たまりの縁のように、下ほど前に出る。上が下より前に出ることはない）。波は先端を横に揺らさず、
 * 液面（5時間と週間のあいだ）を上下に揺らす（シェーダーの surf）。揺れたときは先端全体が前後に動く。
 * シェーダーの front() と同じ式（文字の切り抜きに使う。液面の波は切り抜きには入れない）。値は描くときに読む。
 */
private class LiquidFront(
    private val top: Liquid,
    private val bottom: Liquid,
    private val slosh: Float,
    private val join: Float,
) {
    /** 先端の x（揺れの分だけ前後する。左の端は越えない）。 */
    fun frontOf(liquid: Liquid, width: Float): Float {
        val fill = width * liquid.progress.value
        if (fill <= 0f) return 0f
        return (fill + slosh * LIQUID_SHIFT * liquid.slosh.value).coerceIn(0f, width)
    }

    /** 上の角の丸みの半径（液の長さと、半分の高さを越えない）。 */
    fun radius(front: Float, half: Float): Float = minOf(join, front, half * LIQUID_JOIN_MAX)

    /** 半分（[index] 0 が上・1 が下）の中の液の形を [path] に作る。[width]・[halfHeight] はその半分の大きさ。 */
    fun fill(path: Path, index: Int, width: Float, halfHeight: Float) {
        path.reset()
        val front = frontOf(if (index == 0) top else bottom, width)
        if (front <= 0f) return
        val r = radius(front, halfHeight)
        path.moveTo(0f, 0f)
        for (i in 0..LIQUID_STEPS) {
            val y = halfHeight * i / LIQUID_STEPS
            path.lineTo((front - liquidCorner(y, r)).coerceAtLeast(0f), y)
        }
        path.lineTo(0f, halfHeight)
        path.close()
    }
}

/** 上の角の丸み: 上の縁から [depth] の所で、先端を後ろへ下げる量（半径 [r] の円）。シェーダーの corner() と同じ。 */
private fun liquidCorner(depth: Float, r: Float): Float {
    if (r <= 0f) return 0f
    val c = (r - depth).coerceIn(0f, r)
    return r - kotlin.math.sqrt((r * r - c * c).coerceAtLeast(0f))
}

/** 使った量に応じて error へ寄せる割合（[LIQUID_HEAT_START] から 100% までで 0→[LIQUID_HEAT_MAX]）。 */
private fun heat(fraction: Float): Float =
    ((fraction - LIQUID_HEAT_START) / (1f - LIQUID_HEAT_START)).coerceIn(0f, 1f) * LIQUID_HEAT_MAX

/**
 * 半分の行を 2 枚重ねる。下は下地の上の色、上は液の上で読める色で、液の形に切り抜く。
 * 境目に掛かった字は途中で色が変わる（マスター指定 2026-12-02）。液の形は描くときに読む（再構成しない）。
 */
@Composable
private fun DualMeterHalf(half: MeterHalf, group: String?, front: LiquidFront, index: Int, inverse: Color) {
    val path = remember { Path() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
        DualMeterRow(half, group, index, inverse = null)
        Box(
            Modifier.matchParentSize().drawWithContent {
                front.fill(path, index, size.width, size.height)
                clipPath(path) { this@drawWithContent.drawContent() }
            },
            contentAlignment = Alignment.CenterStart,
        ) {
            DualMeterRow(half, group, index, inverse = inverse)
        }
    }
}

/**
 * 液面の帯のシェーダー（AGSL）。境目は fbm のノイズでうねらせて 2 色を混ぜ、液の中には流れる光、先端の手前に薄いハイライト。
 * 先端の式は [liquidEdge] と同じ。
 */
private val LIQUID_SHADER = """
uniform float2 size;
uniform float time;
uniform float halfH;
uniform float topFill;
uniform float bottomFill;
uniform float topR;
uniform float bottomR;
uniform float surfAmp;
uniform float topAmp;
uniform float blend;
uniform float rim;
layout(color) uniform half4 topColor;
layout(color) uniform half4 bottomColor;
layout(color) uniform half4 topBack;
layout(color) uniform half4 bottomBack;

float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x), mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
}
float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) { v += a * noise(p); p *= 2.0; a *= 0.5; }
    return v;
}
// 上の角の丸み（liquidCorner と同じ）
float corner(float d, float r) {
    if (r <= 0.0) return 0.0;
    float c = clamp(r - d, 0.0, r);
    return r - sqrt(max(r * r - c * c, 0.0));
}
half4 main(float2 p) {
    float2 q = p / halfH;
    // 液面（5時間と週間のあいだ）は横に流れる波で上下に揺れる。週間の液の先端に近づくと静かになる
    float k = 6.2831853 / halfH;
    float wave = surfAmp * ($LIQUID_WAVE_1 * sin(p.x * k / 3.0 + time * $LIQUID_SPEED_1) + $LIQUID_WAVE_2 * sin(p.x * k / 1.7 - time * $LIQUID_SPEED_2));
    float calm = 1.0 - smoothstep(bottomFill - bottomR * 2.0 - 1.0, bottomFill, p.x);
    float surf = halfH + wave * calm;
    // 5時間の液にも上の液面がある（帯の上の縁のすぐ下）。週間とは逆向きに流れる別の波で揺らす。
    // 液面より上も隙間にせず、明るい液で埋める（波は明るさの境目で見せる。マスター指定 2026-12-02）
    float topWave = topAmp * ($LIQUID_WAVE_1 * sin(p.x * k / 2.3 - time * $LIQUID_SPEED_2 + 1.3) + $LIQUID_WAVE_2 * sin(p.x * k / 1.3 + time * $LIQUID_SPEED_1));
    // 天井近く（ふだん 1.2dp）を小さく（±0.6dp）揺れる
    float lid = topAmp * $LIQUID_LID_DEPTH + topWave * $LIQUID_LID_WAVE;
    // 先端は縦にまっすぐ、上の角だけ丸い（下ほど前に出る）
    float fTop = topFill - corner(p.y, topR);
    float fBottom = bottomFill - corner(p.y - surf, bottomR);
    float inTop = clamp(fTop - p.x + 0.5, 0.0, 1.0) * clamp(surf - p.y + 0.5, 0.0, 1.0);
    float inBottom = clamp(fBottom - p.x + 0.5, 0.0, 1.0) * clamp(p.y - surf + 0.5, 0.0, 1.0);
    float inside = clamp(inTop + inBottom, 0.0, 1.0);
    // 2 つの液が接する所だけ、流れるノイズでうねらせて色を溶け合わせる
    float warp = fbm(q * 1.3 + float2(time * 0.35, -time * 0.2));
    float mid = surf + (warp - 0.5) * blend * 2.0;
    float m = smoothstep(mid - blend, mid + blend, p.y);
    float under = clamp(bottomFill - p.x + 0.5, 0.0, 1.0);
    float over = clamp(topFill - p.x + 0.5, 0.0, 1.0);
    half4 cTop = mix(topColor, bottomColor, half(m * under));
    half4 cBottom = mix(topColor, bottomColor, half(mix(1.0, m, over)));
    half4 liquid = (cTop * half(inTop) + cBottom * half(inBottom)) / half(max(inside, 0.0001));
    // 液の中を流れる光
    float shimmer = fbm(float2(q.x * 0.9 - time * 0.4, q.y * 1.6 + time * 0.15));
    liquid.rgb *= half(0.9 + 0.2 * shimmer);
    // 5時間の上の液面より上は、同じ液を明るくした層
    float cap = clamp(lid - p.y + 0.5, 0.0, 1.0) * inTop;
    liquid.rgb = mix(liquid.rgb, half3(1.0), half(cap * $LIQUID_CAP_LIGHT));
    // 先端と、むき出しの液面の手前の薄いハイライト
    float rTop = (1.0 - smoothstep(0.0, rim, fTop - p.x)) * inTop;
    float rBottom = (1.0 - smoothstep(0.0, rim, fBottom - p.x)) * inBottom;
    float rSurf = (1.0 - smoothstep(0.0, rim * 0.6, p.y - surf)) * inBottom * (1.0 - over);
    float rLid = (1.0 - smoothstep(0.0, rim * 0.6, p.y - lid)) * inTop * (1.0 - cap);
    float r = max(max(max(rTop, rBottom), rSurf), rLid);
    liquid.rgb = mix(liquid.rgb, half3(1.0), half(r * 0.22));
    float mb = smoothstep(halfH - blend, halfH + blend, p.y);
    half4 back = mix(topBack, bottomBack, half(mb));
    return mix(back, liquid, half(inside));
}
"""
/**
 * 2 段の帯の半分の行（左に割合、右端に「枠の名前 / リセットまでの残り」）。[inverse] があれば文字はすべてその色。
 * 余白は帯の外側（上の段は上、下の段は下）だけ 2dp で、5時間と週間のあいだには付けない（マスター指定 2026-12-02）。
 */
@Composable
private fun DualMeterRow(half: MeterHalf, group: String?, index: Int, inverse: Color?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val edge = Spacing.xs / 2
    Row(
        modifier.fillMaxWidth().padding(
            start = Spacing.m,
            end = Spacing.m,
            top = if (index == 0) edge else 0.dp,
            bottom = if (index == 0) 0.dp else edge,
        ),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(half.percent, style = MaterialTheme.typography.labelLarge, color = inverse ?: if (half.warn) colors.error else colors.onSurface, modifier = Modifier.alignByBaseline())
        group?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = inverse ?: colors.onSurfaceVariant, modifier = Modifier.alignByBaseline())
        }
        // 右端に枠の名前とリセットまでの残りをまとめて「1週間 / あと2日3時間」（透かしの代わり。マスター指定 2026-12-02）
        Spacer(Modifier.weight(1f))
        Text(
            half.remaining?.let { stringResource(R.string.usage_window_reset, half.name, it) } ?: half.name,
            style = MaterialTheme.typography.labelMedium,
            // 割合と同じ文字色を 60% の濃さに（液の外も上も同じ割合。マスター指定 2026-12-02）
            color = (inverse ?: colors.onSurface).copy(alpha = METER_META_ALPHA),
            textAlign = TextAlign.End,
            modifier = Modifier.alignByBaseline(),
        )
    }
}



/** ポップアップが出るときの最初の大きさ（M3 のメニューと同じ 0.8 倍）。 */
private const val MENU_START_SCALE = 0.8f

/** シートを画面の透かす元に加えるときの重なり順（会話の上）。 */
private const val SHEET_HAZE_Z_INDEX = 1f
