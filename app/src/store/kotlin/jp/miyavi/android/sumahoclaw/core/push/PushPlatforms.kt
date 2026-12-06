package jp.miyavi.android.sumahoclaw.core.push

import android.content.Context

/** ストア版（flavor store）: 即時通知を使わない。Firebase を含めない（spec 011 FR-002）。 */
internal object PushPlatforms {
    @Suppress("UNUSED_PARAMETER")
    fun create(context: Context): PushPlatform = NoPushPlatform
}
