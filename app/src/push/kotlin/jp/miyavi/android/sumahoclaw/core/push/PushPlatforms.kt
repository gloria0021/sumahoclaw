package jp.miyavi.android.sumahoclaw.core.push

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** 自分用の版（flavor push）: FCM の宛先を取る（spec 011）。Firebase に依存するのはこの source set だけ。 */
internal object PushPlatforms {
    @Suppress("UNUSED_PARAMETER")
    fun create(context: Context): PushPlatform = FirebasePushPlatform
}

private object FirebasePushPlatform : PushPlatform {
    override val available = true

    override suspend fun token(): String? = suspendCancellableCoroutine { continuation ->
        runCatching {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (continuation.isActive) continuation.resume(task.result.takeIf { task.isSuccessful && !it.isNullOrBlank() })
            }
        }.onFailure { if (continuation.isActive) continuation.resume(null) }
    }
}
