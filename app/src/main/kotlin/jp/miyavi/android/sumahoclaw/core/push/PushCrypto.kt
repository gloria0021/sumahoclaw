package jp.miyavi.android.sumahoclaw.core.push

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 即時通知の本文の暗号（spec 011 research R13）。AES-256-GCM で、`nonce（12 バイト）‖ 暗号文 ‖ tag（16 バイト）` を base64url にしたもの。
 * 送り手の lib/content.mjs と同じ形。鍵は端末が作り、登録のときに送り手へ渡す。
 */
internal object PushCrypto {
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BYTES = 32

    fun newKey(random: SecureRandom = SecureRandom()): String =
        base64Url(ByteArray(KEY_BYTES).also(random::nextBytes))

    /** AAD（`sumahoclaw-push-v1|kind|at|ref`）。平文の項目と本文の組み替えを防ぐ。 */
    fun aad(message: PushMessage): ByteArray = "${PushProtocol.NAME}|${message.kind.wire}|${message.at}|${message.ref}".toByteArray(Charsets.UTF_8)

    /** 解けなければ null（鍵が違う・壊れている・組み替えられた）。 */
    fun decrypt(keyBase64Url: String, aad: ByteArray, sealed: String): String? = runCatching {
        val key = Base64.getUrlDecoder().decode(keyBase64Url)
        require(key.size == KEY_BYTES)
        val raw = Base64.getUrlDecoder().decode(sealed)
        require(raw.size > NONCE_BYTES + TAG_BITS / 8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, raw, 0, NONCE_BYTES))
        cipher.updateAAD(aad)
        String(cipher.doFinal(raw, NONCE_BYTES, raw.size - NONCE_BYTES), Charsets.UTF_8)
    }.getOrNull()

    /** テストと検証用（端末は暗号化しない）。 */
    fun encrypt(keyBase64Url: String, aad: ByteArray, plain: String, nonce: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(Base64.getUrlDecoder().decode(keyBase64Url), "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad)
        return base64Url(nonce + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
