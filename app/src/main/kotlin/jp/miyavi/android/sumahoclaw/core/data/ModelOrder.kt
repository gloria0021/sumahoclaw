package jp.miyavi.android.sumahoclaw.core.data

/**
 * モデルの一覧の並び（マスター指定 2026-12-12）: プロバイダごとにまとめ、その中を推論性能の高い順にする。
 * 例: GPT-6.3 Astra, GPT-6.2 Astra, GPT-6.2 Sol, GPT-6.1 Sol, GPT-6.1 Terra, GPT-6 Luna / Fable, Opus 5.5
 *
 * - プロバイダの順は Gateway の一覧に最初に出た順（Gateway は既定のモデルを先頭に返すので、既定のプロバイダが先）
 * - 同じプロバイダの中は、系列名の順（[MODEL_TIERS]）→ 版の新しい順 → Gateway の順
 * - 表に無い系列名のモデルは、そのプロバイダの最後に Gateway の順で置く
 *
 * Gateway の `models.list` は性能の順位を返さない（`recommended` やタグはあるが性能の順ではない）ので、系列名の順はアプリで持つ。
 * 新しい系列名が出たら [MODEL_TIERS] に足す。
 */
internal fun sortedModels(models: List<ModelChoice>): List<ModelChoice> {
    val providerOrder = models.map { it.provider() }.distinct()
    return models.withIndex().sortedWith(
        compareBy<IndexedValue<ModelChoice>> { providerOrder.indexOf(it.value.provider()) }
            .thenBy { modelTier(it.value.reference) ?: Int.MAX_VALUE }
            .thenComparator { a, b -> compareVersions(modelVersion(b.value.reference), modelVersion(a.value.reference)) }
            .thenBy { it.index },
    ).map { it.value }
}

private fun ModelChoice.provider(): String = reference.substringBefore('/', "").lowercase()

/**
 * 系列名の推論性能の順（強い順）。プロバイダをまたいで比べるためではなく、同じプロバイダの中で並べるためのもの。
 * OpenAI: Astra > Sol > Terra > Luna。Anthropic: Fable > Opus > Sonnet > Haiku（マスター指定 2026-12-12）。
 */
private val MODEL_TIERS = listOf("astra", "sol", "terra", "luna", "fable", "opus", "sonnet", "haiku")

/** モデルの id の中の系列名の順位。無ければ null。 */
internal fun modelTier(reference: String): Int? =
    reference.substringAfter('/').lowercase().split('-', '.', '_', ':').firstNotNullOfOrNull { word ->
        MODEL_TIERS.indexOf(word).takeIf { it >= 0 }
    }

/** id の中の版（「gpt-6.2-sol」→ [6, 2]、「claude-opus-5-5」→ [5, 5]）。日付のような長い数字は版に数えない。 */
internal fun modelVersion(reference: String): List<Int> =
    VERSION_PART.findAll(reference.substringAfter('/')).map { it.value.toInt() }.toList()

private val VERSION_PART = Regex("(?<![0-9])[0-9]{1,3}(?![0-9])")

/** 版を前から比べる。前が同じなら、続きのある方（6.2 と 6 なら 6.2）が新しい。 */
private fun compareVersions(a: List<Int>, b: List<Int>): Int {
    for (i in 0 until minOf(a.size, b.size)) if (a[i] != b[i]) return a[i].compareTo(b[i])
    return a.size.compareTo(b.size)
}
