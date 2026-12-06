package jp.miyavi.android.sumahoclaw.core.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import jp.miyavi.android.sumahoclaw.SumahoClawApp
import kotlinx.coroutines.runBlocking

/**
 * FCM の受け口（spec 011）。onMessageReceived は裏の糸で呼ばれ、戻るまでプロセスが保たれる（約 20 秒まで）。
 * 処理は PushManager が 15 秒で区切る。
 */
class SumahoFirebaseService : FirebaseMessagingService() {
    private val push get() = (application as SumahoClawApp).container.push

    override fun onMessageReceived(message: RemoteMessage) {
        runBlocking { push.handle(message.data) }
    }

    override fun onNewToken(token: String) {
        push.onNewToken()
    }
}
