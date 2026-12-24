package jp.miyavi.android.sumahoclaw.core.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PendingApprovalTest {
    @Test fun honorsAdvertisedDecisionsAndShowsWarning() {
        val item = parsePendingApproval(ApprovalKind.EXEC, Json.parseToJsonElement("""
            {"id":"a1","createdAtMs":100,"expiresAtMs":200,"request":{
                "command":"git status","agentId":"main","sessionKey":"agent:main:main",
                "warningText":"Review required","allowedDecisions":["deny","allow-once","future"]}}
        """))
        assertNotNull(item)
        assertEquals("Review required", item?.warning)
        assertEquals("agent:main:main", item?.sessionKey)
        assertEquals(setOf(ApprovalDecision.DENY, ApprovalDecision.ONCE), item?.decisions)
    }

    @Test fun missingDecisionsNeverEnablePermanentApproval() {
        val item = parsePendingApproval(ApprovalKind.PLUGIN, Json.parseToJsonElement("""
            {"id":"p1","createdAtMs":100,"expiresAtMs":200,"request":{"title":"Review plugin action"}}
        """))
        assertEquals(setOf(ApprovalDecision.DENY, ApprovalDecision.ONCE), item?.decisions)
    }

    @Test fun invalidApprovalIsRejected() {
        assertNull(parsePendingApproval(ApprovalKind.EXEC, Json.parseToJsonElement("""
            {"id":"a1","createdAtMs":100,"expiresAtMs":99,"request":{"command":"git status"}}
        """)))
    }

    /** 設定変更は題が固定なので、変更の中身を本文にする。警告（エラー色）には入れない。 */
    @Test fun systemAgentShowsTheChangeItself() {
        val item = parsePendingApproval(ApprovalKind.SYSTEM_AGENT, Json.parseToJsonElement("""
            {"approvalKind":"system-agent","id":"system-agent:0b1c","createdAtMs":100,"expiresAtMs":200,"request":{
                "title":"OpenClaw change","description":"Set tools.exec.reviewer.model\nto openai/x","command":"Set tools.exec.reviewer.model\nto openai/x",
                "proposalHash":"ab","allowedDecisions":["allow-once","deny"],"agentId":"architect","sessionKey":"agent:architect:main","runId":null}}
        """))!!
        assertEquals("Set tools.exec.reviewer.model\nto openai/x", item.detail)
        assertNull(item.warning)
        assertEquals("architect", item.agentId)
        assertEquals("agent:architect:main", item.sessionKey)
        assertEquals(setOf(ApprovalDecision.DENY, ApprovalDecision.ONCE), item.decisions)
        // 中身が読めないものは、見ないまま許可させない
        assertNull(parsePendingApproval(ApprovalKind.SYSTEM_AGENT, Json.parseToJsonElement("""
            {"id":"system-agent:1","createdAtMs":100,"expiresAtMs":200,"request":{"title":"OpenClaw change"}}
        """)))
    }
}
