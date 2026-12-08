package jp.miyavi.android.sumahoclaw.core.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** コンテキストの圧縮などのお知らせを、利用者の吹き出しにしない（マスター指定 2026-11-24）。 */
class SystemNoticeParseTest {
    private fun parse(json: String) = Parse.message(Json.parseToJsonElement(json).jsonObject, 0)!!

    @Test fun claudeCliCompactSummary_isCompactionNotice() {
        val m = parse("""{"role":"user","content":"This session is being continued from a previous conversation that ran out of context.","provenance":{"kind":"internal_system","sourceTool":"cli_harness_context"}}""")
        assertEquals(SystemNotice.Compaction(null, null), m.notice)
        assertEquals(ChatMessage.Role.SYSTEM, m.role)
    }

    @Test fun otherHarnessContext_isInjectedContext() {
        val m = parse("""{"role":"user","content":"extra","provenance":{"kind":"internal_system","sourceTool":"cli_harness_context"}}""")
        assertEquals(SystemNotice.InjectedContext, m.notice)
    }

    @Test fun openclawCompactionMarker_keepsTokens() {
        val m = parse("""{"role":"system","content":"summary","__openclaw":{"kind":"compaction","id":"c1","tokensBefore":120000,"tokensAfter":18000}}""")
        assertEquals(SystemNotice.Compaction(120000, 18000), m.notice)
    }

    @Test fun automationMessage_isForwardedNoticeWithJobName() {
        val m = parse(
            """{"role":"assistant","content":"patrol","senderSession":{"sessionKey":"agent:architect:cron:28bc:run:5277","agentId":"architect","label":"ムーンショット見回り"},"provenance":{"kind":"inter_session","sourceSessionKey":"agent:architect:cron:28bc:run:5277","sourceTool":"sessions_send"}}""",
        )
        assertEquals(SystemNotice.Forwarded("ムーンショット見回り", "architect", automation = true), m.notice)
        assertEquals(ChatMessage.Role.SYSTEM, m.role)
        assertTrue(m.interSession)
    }

    @Test fun otherAgentMessage_isForwardedNoticeWithoutLabel() {
        val m = parse("""{"role":"assistant","content":"review please","provenance":{"kind":"inter_session","sourceSessionKey":"agent:wordsmith:main"}}""")
        assertEquals(SystemNotice.Forwarded(null, "wordsmith", automation = false), m.notice)
    }

    @Test fun ordinaryUserMessage_hasNoNotice() {
        val m = parse("""{"role":"user","content":"hello"}""")
        assertNull(m.notice)
        assertEquals(ChatMessage.Role.USER, m.role)
    }

    private fun raw(json: String) = Parse.message(Json.parseToJsonElement(json).jsonObject, 0)

    @Test fun cliLocalCommandStdout_isHidden() {
        assertNull(raw("""{"role":"user","content":"<local-command-stdout>Compacted PostCompact [hook]</local-command-stdout>","__openclaw":{"importedFrom":"claude-cli"}}"""))
    }

    @Test fun gatewayCompactedReply_isHidden_butFailureStays() {
        assertNull(raw("""{"role":"assistant","model":"gateway-injected","content":[{"type":"text","text":"\u2699\ufe0f Compaction finished (resulting context unknown)"}]}"""))
        assertEquals(ChatMessage.Role.ASSISTANT, raw("""{"role":"assistant","model":"gateway-injected","content":[{"type":"text","text":"\u2699\ufe0f Compaction failed: x"}]}""")!!.role)
    }

    @Test fun compactCommand_detection() {
        assertTrue(isCompactCommand(" /compact "))
        assertTrue(isCompactCommand("/compact keep the API notes"))
        assertFalse(isCompactCommand("/compacted"))
    }

    @Test fun resetCommands_areResetNotices_keepingRunId() {
        val soft = parse("""{"role":"user","content":"/reset soft","idempotencyKey":"r1:user"}""")
        assertEquals(SystemNotice.Reset(ResetKind.SOFT), soft.notice)
        assertEquals(ChatMessage.Role.SYSTEM, soft.role)
        // 送信の受け付け待ちとの突き合わせに使うので、送信 ID は残す
        assertEquals("r1", soft.runId)
        assertEquals(SystemNotice.Reset(ResetKind.RESET), parse("""{"role":"user","content":" /reset "}""").notice)
        assertEquals(SystemNotice.Reset(ResetKind.NEW), parse("""{"role":"user","content":"/new"}""").notice)
        // 続けて文を書いたもの・アシスタントの発言はふつうのまま
        assertNull(parse("""{"role":"user","content":"/reset soft then continue"}""").notice)
        assertNull(parse("""{"role":"assistant","content":"/reset"}""").notice)
    }

    @Test fun gatewayResetMarker_isResetNotice() {
        val m = parse("""{"role":"system","content":[{"type":"text","text":"Reset"}],"__openclaw":{"kind":"reset","id":"x"}}""")
        assertEquals(SystemNotice.Reset(ResetKind.UNKNOWN), m.notice)
    }

    @Test fun startupPromptAndResetAcks_areHidden() {
        assertNull(raw("""{"role":"user","content":"A new session was started via /new or /reset. Execute your Session Startup sequence now","__openclaw":{"importedFrom":"claude-cli"}}"""))
        assertNull(raw("""{"role":"assistant","model":"gateway-injected","content":[{"type":"text","text":"\u2705 Session reset."}]}"""))
        assertNull(raw("""{"role":"assistant","content":[{"type":"text","text":"\u2705 New session started."}]}"""))
    }

    @Test fun adjacentResetMarker_isMergedIntoCommand() {
        val marker = parse("""{"role":"system","content":"Reset","__openclaw":{"kind":"reset","id":"b"}}""")
        val command = parse("""{"role":"user","content":"/reset","idempotencyKey":"r2:user"}""")
        val hello = parse("""{"role":"user","content":"hello"}""")
        assertEquals(listOf(command, hello), withoutDuplicateResets(listOf(marker, command, hello)))
        assertEquals(listOf(command, hello), withoutDuplicateResets(listOf(command, marker, hello)))
        // 単独の区切り（自動の切り替えなど）は残す
        assertEquals(listOf(hello, marker, hello), withoutDuplicateResets(listOf(hello, marker, hello)))
    }

    // ---- Skill Workshop の学習の知らせ（2026-12-08）----

    private val learnedText = "💾 Learned: updated `automation-chat-delivery` (定期通知を標準配信に一本化). Say \\\"undo\\\" to revert this skill change."

    private fun learned(mirror: String) = parse(
        """{"role":"assistant","provider":"openclaw","model":"delivery-mirror","content":[{"type":"text","text":"$learnedText"}],"openclawDeliveryMirror":$mirror,"__openclaw":{"id":"e42"}}""",
    )

    @Test fun skillWorkshopNotice_isSkillsLearned() {
        val m = learned(
            """{"kind":"plugin-notice","pluginId":"skill-workshop","type":"skills-changed","data":{"agentId":"oracle","runId":"run-1","skills":[{"name":"automation-chat-delivery","action":"updated","summary":"定期通知を標準配信に一本化"},{"name":"new-skill","action":"created"}]}}""",
        )
        assertEquals(
            SystemNotice.SkillsLearned(
                "oracle", "run-1",
                listOf(
                    LearnedSkill("automation-chat-delivery", LearnedAction.UPDATED, "定期通知を標準配信に一本化"),
                    LearnedSkill("new-skill", LearnedAction.CREATED, null),
                ),
            ),
            m.notice,
        )
        // 吹き出しではなくシステムの行。記録の id をそのまま使う（読み直しても同じ行になり、二重に出ない）
        assertEquals(ChatMessage.Role.SYSTEM, m.role)
        assertEquals("e42", m.id)
    }

    @Test fun learnedLookalikeWithoutMarker_staysAssistantReply() {
        // 本文が同じでも、印が無ければ普通の返答（本文では見分けない）
        val m = parse("""{"role":"assistant","content":[{"type":"text","text":"$learnedText"}]}""")
        assertNull(m.notice)
        assertEquals(ChatMessage.Role.ASSISTANT, m.role)
    }

    @Test fun otherPluginNoticesAndBrokenData_stayAssistantReply() {
        val skills = """[{"name":"s","action":"updated"}]"""
        listOf(
            """{"kind":"plugin-notice","pluginId":"other","type":"skills-changed","data":{"agentId":"a","runId":"r","skills":$skills}}""",
            """{"kind":"plugin-notice","pluginId":"skill-workshop","type":"other","data":{"agentId":"a","runId":"r","skills":$skills}}""",
            """{"kind":"channel-final","pluginId":"skill-workshop","type":"skills-changed","data":{"agentId":"a","runId":"r","skills":$skills}}""",
            """{"kind":"plugin-notice","pluginId":"skill-workshop","type":"skills-changed","data":{"agentId":"a","skills":$skills}}""",
            """{"kind":"plugin-notice","pluginId":"skill-workshop","type":"skills-changed","data":{"agentId":"a","runId":"r","skills":[]}}""",
            """{"kind":"plugin-notice","pluginId":"skill-workshop","type":"skills-changed","data":{"agentId":"a","runId":"r","skills":[{"name":"s","action":"renamed"}]}}""",
        ).forEach { mirror ->
            val m = learned(mirror)
            assertNull(mirror, m.notice)
            assertEquals(mirror, ChatMessage.Role.ASSISTANT, m.role)
        }
    }
}
