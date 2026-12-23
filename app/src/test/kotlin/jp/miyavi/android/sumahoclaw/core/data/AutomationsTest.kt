package jp.miyavi.android.sumahoclaw.core.data

import jp.miyavi.android.sumahoclaw.feature.automation.ScheduleSummary
import jp.miyavi.android.sumahoclaw.feature.automation.AutomationCadence
import jp.miyavi.android.sumahoclaw.feature.automation.cadenceOf
import jp.miyavi.android.sumahoclaw.feature.automation.ClockTime
import jp.miyavi.android.sumahoclaw.feature.automation.summarizeCron
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自動化の読み取り・予定の言葉・更新の差分（spec の cron.*）。 */
class AutomationsTest {
    private val sample = Json.parseToJsonElement(
        """
        {"id":"j1","name":"OpenClaw更新チェック","description":"毎日確認","enabled":true,"agentId":"kino",
         "configRevision":"rev-1","schedule":{"kind":"cron","expr":"0 0 * * *","tz":"Asia/Tokyo"},
         "sessionTarget":"isolated","wakeMode":"now",
         "payload":{"kind":"agentTurn","message":"確認して","thinking":"high","timeoutSeconds":600},
         "delivery":{"mode":"announce"},
         "state":{"nextRunAtMs":2000,"lastRunAtMs":1000,"lastRunStatus":"error","lastError":"boom"}}
        """.trimIndent(),
    ).jsonObject

    @Test fun parse_readsScheduleStateAndPayload() {
        val job = parseAutomation(sample)!!
        assertEquals("OpenClaw更新チェック", job.name)
        assertEquals(CronSchedule.Cron("0 0 * * *", "Asia/Tokyo"), job.schedule)
        assertEquals(CronPayload.AgentTurn("確認して", null, "high", 600), job.payload)
        assertEquals(CronDeliveryMode.ANNOUNCE, job.delivery)
        assertEquals(2000L, job.nextRunAtMs)
        assertEquals(CronRunStatus.ERROR, job.lastRunStatus)
        assertEquals("boom", job.lastError)
        assertEquals("rev-1", job.configRevision)
    }

    @Test fun list_followsPages_andSkipsOtherOwners() = runBlocking {
        val pages = listOf(
            """{"jobs":[{"id":"a","name":"A","enabled":true,"schedule":{"kind":"every","everyMs":3600000},"payload":{"kind":"systemEvent","text":"t"}}],"nextOffset":1}""",
            """{"jobs":[{"id":"b","name":"B","enabled":false,"agentId":"other","schedule":{"kind":"at","at":"x"},"payload":{"kind":"systemEvent","text":"t"}}]}""",
        )
        var call = 0
        val jobs = listAutomations("kino") { Json.parseToJsonElement(pages[call++]) }
        assertEquals(listOf("a"), jobs.map { it.id })
        assertEquals(CronSchedule.Every(3_600_000), jobs.single().schedule)
    }

    @Test fun cronSummaries() {
        fun t(h: Int, m: Int) = ClockTime(h, m)
        assertEquals(ScheduleSummary.Daily(listOf(t(0, 0))), summarizeCron("0 0 * * *"))
        assertEquals(ScheduleSummary.Daily(listOf(t(4, 30))), summarizeCron("30 4 * * *"))
        assertEquals(ScheduleSummary.Weekdays(listOf(t(9, 0))), summarizeCron("0 9 * * 1-5"))
        assertEquals(ScheduleSummary.Weekly(listOf(1, 3), listOf(t(9, 0))), summarizeCron("0 9 * * MON,WED"))
        assertEquals(ScheduleSummary.Monthly(listOf(1), listOf(t(8, 0))), summarizeCron("0 8 1 * *"))
        assertEquals(ScheduleSummary.EveryMinutes(15), summarizeCron("*/15 * * * *"))
        assertEquals(ScheduleSummary.Hourly(listOf(5)), summarizeCron("5 * * * *"))
        assertEquals(ScheduleSummary.EveryHours(3, 0), summarizeCron("0 */3 * * *"))
        assertEquals(ScheduleSummary.Raw("0 0 1 1 *"), summarizeCron("0 0 1 1 *"))
        // 複数（マスター指定 2026-12-09）
        assertEquals(ScheduleSummary.Daily(listOf(t(8, 0), t(14, 0))), summarizeCron("0 8,14 * * *"))
        assertEquals(ScheduleSummary.Monthly(listOf(15, 30), listOf(t(10, 0))), summarizeCron("0 10 15,30 * *"))
        assertEquals(ScheduleSummary.Daily(listOf(t(8, 0), t(8, 30), t(14, 0), t(14, 30))), summarizeCron("0,30 8,14 * * *"))
        assertEquals(ScheduleSummary.Hourly(listOf(0, 30)), summarizeCron("0,30 * * * *"))
    }

    @Test fun patch_containsOnlyChanges() {
        val job = parseAutomation(sample)!!
        val before = AutomationDraft.of(job)
        assertTrue(buildAutomationPatch(job, before, before).isEmpty())

        val after = before.copy(
            name = "新しい名前",
            prompt = "変えた",
            thinking = "",
            schedule = before.schedule.copy(cronExpr = "0 9 * * *"),
        )
        val patch = buildAutomationPatch(job, before, after)
        assertEquals(setOf("name", "payload", "schedule"), patch.keys)
        val payload = patch["payload"] as JsonObject
        assertEquals("agentTurn", payload["kind"]!!.jsonPrimitive.content)
        assertEquals("変えた", payload["message"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, payload["thinking"]) // 空にしたら既定に戻す
        assertFalse("model" in payload)
        val schedule = patch["schedule"] as JsonObject
        assertEquals("0 9 * * *", schedule["expr"]!!.jsonPrimitive.content)
        assertEquals("Asia/Tokyo", schedule["tz"]!!.jsonPrimitive.content)
    }

    @Test fun everyDraft_usesTheLargestWholeUnit() {
        val draft = ScheduleDraft.of(CronSchedule.Every(2 * 86_400_000L))
        assertEquals(ScheduleDraft.EveryUnit.DAYS, draft.everyUnit)
        assertEquals("2", draft.everyAmount)
        assertEquals(CronSchedule.Every(2 * 86_400_000L), draft.toSchedule())
        assertFalse(draft.copy(everyAmount = "0").valid)
        assertNull(ScheduleDraft.of(CronSchedule.Other("event")).toSchedule())
    }

    @Test fun arrange_runOrderGroupsAndCustom() {
        val daily = CronSchedule.Cron("0 8 * * *", null)
        fun job(id: String, enabled: Boolean, next: Long?, lastRun: Long? = null, schedule: CronSchedule = daily) =
            parseAutomation(sample)!!.copy(id = id, name = id, enabled = enabled, nextRunAtMs = next, lastRunAtMs = lastRun, updatedAtMs = null, schedule = schedule)
        val list = listOf(
            job("offNext", enabled = false, next = 1, lastRun = 9_000),
            job("onLater", enabled = true, next = 5_000),
            job("onSoon", enabled = true, next = 2_000),
            job("onNoNext", enabled = true, next = null, lastRun = 7_000),
            job("offOld", enabled = false, next = null, lastRun = 3_000),
            job("monthly", enabled = true, next = 1_000, schedule = CronSchedule.Cron("0 10 15,30 * *", null)),
        )
        // 実行順: 次の実行が近い順で、頻度のまとまりに分ける（無効はいちばん下）
        val grouped = jp.miyavi.android.sumahoclaw.feature.automation.arrangeAutomations(
            list, jp.miyavi.android.sumahoclaw.core.settings.AutomationOrder.RUN, emptyList(),
        )
        assertEquals(listOf(AutomationCadence.DAILY, AutomationCadence.MONTHLY, AutomationCadence.DISABLED), grouped.map { it.cadence })
        assertEquals(listOf("onSoon", "onLater", "onNoNext"), grouped[0].jobs.map { it.id })
        assertEquals(listOf("offNext", "offOld"), grouped[2].jobs.map { it.id })
        // カスタム: 手で並べた順。並べていない新しいものは後ろに実行順で
        val custom = jp.miyavi.android.sumahoclaw.feature.automation.arrangeAutomations(
            list, jp.miyavi.android.sumahoclaw.core.settings.AutomationOrder.CUSTOM,
            listOf("offOld", "onNoNext", "onLater", "gone"),
        )
        assertEquals(listOf("onNoNext", "onLater", "onSoon"), custom[0].jobs.map { it.id })
        assertEquals(listOf("offOld", "offNext"), custom[2].jobs.map { it.id })
    }

    @Test fun cadence_followsDaysPerWeekAndRunsPerDay() {
        fun cadence(schedule: CronSchedule, enabled: Boolean = true) =
            cadenceOf(parseAutomation(sample)!!.copy(enabled = enabled, schedule = schedule))
        fun cron(expr: String) = CronSchedule.Cron(expr, null)
        val hour = 3_600_000L
        // 毎時: 週 5 日以上、その日に 2 回以上（マスター指定 2026-12-23）
        assertEquals(AutomationCadence.HOURLY, cadence(cron("0 * * * *")))
        assertEquals(AutomationCadence.HOURLY, cadence(cron("*/15 * * * *")))
        assertEquals(AutomationCadence.HOURLY, cadence(cron("0 */6 * * *")))
        assertEquals(AutomationCadence.HOURLY, cadence(CronSchedule.Every(hour)))
        assertEquals(AutomationCadence.HOURLY, cadence(CronSchedule.Every(90 * 60_000L)))
        assertEquals(AutomationCadence.HOURLY, cadence(CronSchedule.Every(12 * hour)))
        assertEquals(AutomationCadence.HOURLY, cadence(cron("0 8,14 * * *")))
        assertEquals(AutomationCadence.HOURLY, cadence(cron("0 9-18 * * *")))
        assertEquals(AutomationCadence.HOURLY, cadence(cron("0 9-18/2 * * 1-5")))
        // 毎日: 週 5 日以上、その日に 1 回（24時間ごと・平日も）
        assertEquals(AutomationCadence.DAILY, cadence(cron("0 4 * * *")))
        assertEquals(AutomationCadence.DAILY, cadence(cron("0 9 * * 1-5")))
        assertEquals(AutomationCadence.DAILY, cadence(CronSchedule.Every(24 * hour)))
        // 毎週: 週 1〜4 日。その日に何回動いても毎週（48時間ごと・3日ごと・月木・月曜に 5 回）
        assertEquals(AutomationCadence.WEEKLY, cadence(cron("0 8,14 * * 1")))
        assertEquals(AutomationCadence.WEEKLY, cadence(cron("0 8,10,12,14,16 * * 1")))
        assertEquals(AutomationCadence.WEEKLY, cadence(CronSchedule.Every(48 * hour)))
        assertEquals(AutomationCadence.WEEKLY, cadence(CronSchedule.Every(72 * hour)))
        assertEquals(AutomationCadence.WEEKLY, cadence(cron("0 12 * * 1,4")))
        assertEquals(AutomationCadence.WEEKLY, cadence(cron("0 12 * * 0")))
        // 毎月: 31 日に 1 日以上
        assertEquals(AutomationCadence.MONTHLY, cadence(cron("0 8,10,12,14,16 1 * *")))
        assertEquals(AutomationCadence.MONTHLY, cadence(cron("0 10 15,30 * *")))
        assertEquals(AutomationCadence.MONTHLY, cadence(cron("0 10 1 * *")))
        assertEquals(AutomationCadence.MONTHLY, cadence(CronSchedule.Every(10 * 24 * hour)))
        // その他: 繰り返さない・それより少ない・読めない
        assertEquals(AutomationCadence.OTHER, cadence(CronSchedule.At("2026-12-24T09:00:00+09:00")))
        assertEquals(AutomationCadence.OTHER, cadence(CronSchedule.Other("event")))
        assertEquals(AutomationCadence.OTHER, cadence(cron("0 0 1 1 *")))
        assertEquals(AutomationCadence.OTHER, cadence(cron("0 18-9 * * *")))
        assertEquals(AutomationCadence.OTHER, cadence(cron("0 9 1 * 1")))
        assertEquals(AutomationCadence.OTHER, cadence(CronSchedule.Every(60 * 24 * hour)))
        // 無効はどれでも無効
        assertEquals(AutomationCadence.DISABLED, cadence(cron("0 4 * * *"), enabled = false))
    }

    @Test fun parse_readsUpdatedAt() {
        val job = parseAutomation(Json.parseToJsonElement("""{"id":"j","updatedAtMs":42}""").jsonObject)!!
        assertEquals(42L, job.updatedAtMs)
        assertEquals(42L, job.lastActivityAtMs)
    }
}
