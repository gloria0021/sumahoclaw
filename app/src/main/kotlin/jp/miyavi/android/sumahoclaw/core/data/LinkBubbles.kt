package jp.miyavi.android.sumahoclaw.core.data

import android.content.SharedPreferences

/**
 * 会話から開いたページのバブル（マスター指定 2026-12-14）。セッションごとに最後に開いた 1 つの URL と、バブルを置いた所
 * （左右どちらの端か・上下の割合。全部のセッションで共通）を端末に覚えておく（アプリを閉じても残す）。
 * 鍵は Gateway の接続先とセッションの鍵（[key]）。
 */
class LinkBubbleStore(private val prefs: SharedPreferences) {
    fun url(key: String): String? = prefs.getString(URL_PREFIX + key, null)

    fun put(key: String, url: String) = prefs.edit().putString(URL_PREFIX + key, url).apply()

    fun remove(key: String) = prefs.edit().remove(URL_PREFIX + key).apply()

    /** バブルを置いた所。初めては右端のいちばん下（入力欄のすぐ上）。 */
    fun place(): LinkBubblePlace = LinkBubblePlace(
        end = prefs.getBoolean(PLACE_END, true),
        fraction = prefs.getFloat(PLACE_FRACTION, 1f).coerceIn(0f, 1f),
    )

    fun putPlace(place: LinkBubblePlace) = prefs.edit().putBoolean(PLACE_END, place.end).putFloat(PLACE_FRACTION, place.fraction).apply()

    companion object {
        fun key(endpoint: String?, sessionKey: String?): String? = sessionKey?.let { "${endpoint.orEmpty()}|$it" }

        private const val URL_PREFIX = "url:"
        private const val PLACE_END = "place_end"
        private const val PLACE_FRACTION = "place_fraction"
    }
}

/** バブルを置いた所。[end] は右（書き始めと逆）の端、[fraction] は動かせる範囲の上端 0 〜下端 1。 */
data class LinkBubblePlace(val end: Boolean, val fraction: Float)
