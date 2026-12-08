package jp.miyavi.android.sumahoclaw.core.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationSessionKeyTest {
    @Test fun cronKeys_areAutomation() {
        assertTrue(isAutomationSessionKey("agent:codeholder:cron:4dfaac41-b646-4fe7-aeb5-07a93946d02a"))
        assertTrue(isAutomationSessionKey("agent:architect:cron:e43a9cc5:run:1"))
    }

    @Test fun otherKeys_areNot() {
        assertFalse(isAutomationSessionKey("agent:architect:main"))
        assertFalse(isAutomationSessionKey("agent:architect:dashboard:146ac97a"))
        assertFalse(isAutomationSessionKey("agent:cron:main"))
        assertFalse(isAutomationSessionKey("cron"))
    }
}
