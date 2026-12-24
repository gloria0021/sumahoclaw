package jp.miyavi.android.sumahoclaw.core.push

import jp.miyavi.android.sumahoclaw.core.data.ApprovalDecision
import jp.miyavi.android.sumahoclaw.core.data.ApprovalKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 即時通知の知らせ・暗号・登録の文（spec 011）。送り手の push-sender/test と同じ試験の値を使う。 */
class PushTest {
    private val key = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"
    /** 送り手（push-sender/test/content.test.mjs の VECTOR）が作った暗号文。 */
    private val sealedBySender =
        "AAECAwQFBgcICQoLPCC3fKCLtlXsLPKpi8ub7y41BLrSV30PXRSW7HIHVNt1fMveleP0BOlH_kNsPaDdQMNCoXiixqJLtRA7_Fh_CGeZJft8N7_V_9YmjW8NLMQa-KwSGhoaDN_HvKFJ0sTnujeFq4B91jKZW6LVKA4U"
    private val reply = parsePushMessage(
        mapOf("v" to "1", "kind" to "reply", "at" to "1796513583849", "agentId" to "kino", "sessionKey" to "agent:kino:main", "body" to sealedBySender),
    )!!

    @Test fun decryptsWhatTheSenderEncrypted() {
        val plain = PushCrypto.decrypt(key, PushCrypto.aad(reply), sealedBySender)
        val content = parseReplyContent(plain!!)!!
        assertEquals("キノ", content.agentName)
        assertEquals("朝の予定", content.sessionTitle)
        assertEquals("今日は晴れ。", content.text)
        assertEquals("m1", content.replyId)
    }

    @Test fun encryptMatchesTheSenderVector() {
        val nonce = ByteArray(12) { it.toByte() }
        val json = """{"agentName":"キノ","sessionTitle":"朝の予定","text":"今日は晴れ。","replyId":"m1"}"""
        assertEquals(sealedBySender, PushCrypto.encrypt(key, PushCrypto.aad(reply), json, nonce))
    }

    @Test fun rejectsTamperedOrWrongKey() {
        val moved = reply.copy(sessionKey = "agent:kino:other")
        assertNull(PushCrypto.decrypt(key, PushCrypto.aad(moved), sealedBySender))
        assertNull(PushCrypto.decrypt(PushCrypto.newKey(), PushCrypto.aad(reply), sealedBySender))
        assertNull(PushCrypto.decrypt(key, PushCrypto.aad(reply), "AAAA"))
    }

    @Test fun parsesKindsAndRefs() {
        assertNull(parsePushMessage(mapOf("kind" to "unknown")))
        val approval = parsePushMessage(mapOf("v" to "1", "kind" to "approval", "at" to "5", "approvalKind" to "exec", "approvalId" to "a1"))!!
        assertEquals("exec:a1", approval.ref)
        assertEquals(ApprovalKind.EXEC, approval.approvalKey!!.kind)
        // 自動化の失敗はやめた（会話に出ないものは通知しない。マスター指摘 2026-12-13）。古い送り手から届いても何もしない
        assertNull(parsePushMessage(mapOf("kind" to "automation-failure", "jobId" to "j", "at" to "1")))
        assertTrue(parsePushMessage(mapOf("kind" to "reply", "at" to "1", "sessionKey" to "s", "automation" to "1"))!!.automation)
        // 自動化の実行の終わりは全部届く。識別はジョブと実行の始まり（送り手の refOf と同じ）
        val run = parsePushMessage(mapOf("v" to "1", "kind" to "automation", "at" to "1", "jobId" to "j", "runAt" to "100", "delivered" to "1", "sessionKey" to "agent:o:main"))!!
        assertEquals(PushKind.AUTOMATION, run.kind)
        assertEquals("j:100", run.ref)
        assertTrue(run.delivered)
        assertFalse(parsePushMessage(mapOf("kind" to "automation", "at" to "1", "jobId" to "j", "delivered" to "0"))!!.delivered)
        assertFalse(reply.automation)
        assertFalse(parsePushMessage(mapOf("v" to "2", "kind" to "reply", "at" to "1"))!!.supported)
        assertTrue(reply.expired(1796513583849 + PushProtocol.MAX_AGE_MS + 1))
        assertFalse(reply.expired(1796513583849 + 1000))
        assertTrue(parsePushMessage(mapOf("kind" to "reply"))!!.expired(0))
    }

    /** 設定変更の id はコロンを含む。ref は送り手の refOf と同じ形（AAD に使う）。 */
    @Test fun systemAgentApprovalKeepsColonsInTheId() {
        val message = parsePushMessage(mapOf("v" to "1", "kind" to "approval", "at" to "5", "approvalKind" to "system-agent", "approvalId" to "system-agent:u-1"))!!
        assertEquals(ApprovalKind.SYSTEM_AGENT, message.approvalKey!!.kind)
        assertEquals("system-agent:u-1", message.approvalKey!!.id)
        assertEquals("system-agent:system-agent:u-1", message.ref)
        assertNull(parsePushMessage(mapOf("kind" to "approval", "approvalKind" to "future", "approvalId" to "x"))!!.approvalKey)
    }

    @Test fun approvalContentBuildsPendingApproval() {
        val message = parsePushMessage(mapOf("v" to "1", "kind" to "approval", "at" to "10", "approvalKind" to "plugin", "approvalId" to "p", "agentId" to "a", "sessionKey" to "s"))!!
        val content = parseApprovalContent(
            message,
            """{"agentName":"A","detail":"rm -rf","target":["/w"],"warning":"危ない","decisions":["once","deny","x"],"createdAtMs":1,"expiresAtMs":99,"truncated":true}""",
        )!!
        assertEquals("rm -rf", content.approval.detail)
        assertEquals(setOf(ApprovalDecision.ONCE, ApprovalDecision.DENY), content.approval.decisions)
        assertEquals(listOf("/w"), content.approval.target)
        assertEquals("s", content.approval.sessionKey)
        assertNull(parseApprovalContent(message, """{"detail":""}"""))
    }

    @Test fun replyContentImageOnly() {
        val content = parseReplyContent("""{"text":"","image":true}""")
        assertNotNull(content)
        assertTrue(content!!.imageOnly)
        assertNull(parseReplyContent("""{"text":""}"""))
    }

    @Test fun signedTextMatchesTheSender() {
        assertEquals(
            "sumahoclaw-push-v1|register|d|tok|${PushCrypto.sha256Hex(key)}|5",
            senderSignedText(SenderAction.REGISTER, "d", "tok", key, 5),
        )
        assertEquals("sumahoclaw-push-v1|test|d|||5", senderSignedText(SenderAction.TEST, "d", null, null, 5))
    }

    @Test fun defaultSenderUrlFollowsTheGateway() {
        assertEquals("https://server.tail705122.ts.net:18791/", defaultSenderUrl("wss://server.tail705122.ts.net"))
        assertEquals("https://h:18791/", defaultSenderUrl("wss://h:8443/ws"))
        // 鍵を送るので https だけ。ws:// の Gateway では既定の送り手を決めない
        assertNull(defaultSenderUrl("ws://192.168.1.5:18789"))
        assertNull(defaultSenderUrl("ws://100.90.72.83:18789"))
        // IPv6 の住所も組める
        assertEquals("https://[fd7a:115c:a1e0::1]:18791/", defaultSenderUrl("wss://[fd7a:115c:a1e0::1]:443/"))
        assertNull(defaultSenderUrl("nope"))
        assertEquals("https://h/sumahoclaw-push/register", senderEndpoint("https://h/sumahoclaw-push/", "register"))
    }

    @Test fun senderTransportMustBeEncrypted() {
        assertTrue(senderTransportSafe("https://example.com:18791/"))
        assertTrue(senderTransportSafe("https://[fd7a:115c:a1e0::1]:18791/"))
        assertFalse(senderTransportSafe("http://100.64.0.1:18791/"))
        assertFalse(senderTransportSafe("http://server.tail705122.ts.net:18791/"))
        assertFalse(senderTransportSafe("http://192.168.1.5:18791/"))
        assertFalse(senderTransportSafe("nope"))
    }

    @Test fun senderUrlsCompareNormalized() {
        assertEquals("https://h.ts.net:18791/", normalizeSenderUrl(" HTTPS://H.ts.net:18791 "))
        assertEquals(normalizeSenderUrl("https://h/push"), normalizeSenderUrl("https://h/push/"))
        assertEquals(normalizeSenderUrl("https://[fd7a::1]:18791/"), normalizeSenderUrl("https://[FD7A::1]:18791/"))
        // 既定の番号の有無・前の版で保存した末尾の / の違いも同じ送り手
        assertEquals(normalizeSenderUrl("https://host/"), normalizeSenderUrl("https://host:443/"))
        assertEquals(normalizeSenderUrl("https://host:18791"), normalizeSenderUrl("https://host:18791/"))
    }
}
