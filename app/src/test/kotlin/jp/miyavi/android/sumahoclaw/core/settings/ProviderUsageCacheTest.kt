package jp.miyavi.android.sumahoclaw.core.settings

import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderUsageCacheTest {
    @Test fun clearingOneGatewayDoesNotExposeOrClearAnother() {
        val prefs = mutablePreferencesOf()
        val a = "wss://one.example"
        val b = "wss://two.example"
        prefs.saveProviderUsage(a, "first")
        assertNull(prefs[providerUsageKey(b)])
        assertFalse(providerUsageKey(a).name.contains(a))
        prefs.saveProviderUsage(b, "second")
        prefs.saveProviderUsage(a, null)
        assertNull(prefs[providerUsageKey(a)])
        assertEquals("second", prefs[providerUsageKey(b)])
    }
}
