package jp.miyavi.android.sumahoclaw.feature.chat.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 利用者のメッセージの頭のコマンドの見分け（マスター指定 2026-12-13）。 */
class CommandHeadTest {
    private val names = setOf("goal", "status", "model", "compact")

    @Test fun knownCommand_splitsNameAndArguments() {
        assertEquals(CommandHead("goal", "全部実装終えるまで進めてOK"), commandHead("/goal 全部実装終えるまで進めてOK", names))
        assertEquals(CommandHead("status", ""), commandHead("/status", names))
        assertEquals(CommandHead("Model", "opus"), commandHead("/Model  opus", names))
        assertEquals(CommandHead("goal", "1行目\n2行目"), commandHead("/goal\n1行目\n2行目", names))
    }

    @Test fun pathsUnknownNamesAndEmptyCatalog_areNotCommands() {
        assertNull(commandHead("/home/mi/Dev を見て", names))
        assertNull(commandHead("/unknown 何か", names))
        assertNull(commandHead("goal 全部", names))
        assertNull(commandHead("/", names))
        assertNull(commandHead("/goal 全部", emptySet()))
    }

    @Test fun prefixPadsTheNameForTheChip() {
        assertEquals(6, commandChipLength("goal"))
        assertEquals(commandChipLength("goal") + 1, commandPrefix("goal", hasArgs = true).length)
        assertEquals(commandChipLength("goal"), commandPrefix("goal", hasArgs = false).length)
    }
}
