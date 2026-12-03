package jp.miyavi.android.sumahoclaw.feature.terminal

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import jp.miyavi.android.sumahoclaw.feature.chat.message.webUri

/**
 * ターミナルの URL を端末のブラウザで開く（spec 010 FR-003、research R2）。会話のリンクと違い Custom Tabs は使わず、
 * 別のタスクで開く（認証アプリと行き来してもページの状態をブラウザが持つ）。開けたら true。
 */
internal fun openInBrowser(context: Context, url: String): Boolean {
    val uri = webUri(url) ?: return false
    val intent = Intent(Intent.ACTION_VIEW, uri)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

/** コード・URL をコピーする。端末のクリップボードの表示に中身を出さない（原則 IV）。 */
internal fun copySensitive(context: Context, label: String, text: String) {
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
}
