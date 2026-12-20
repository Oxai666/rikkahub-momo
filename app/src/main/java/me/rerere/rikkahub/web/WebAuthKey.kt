package me.rerere.rikkahub.web

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * 从 Web 访问密码派生 HS256 签名密钥。
 *
 * 之前直接把密码当 HMAC key（拿到一个 token 就能离线快速穷举口令）；现在用
 * PBKDF2-HMAC-SHA256 120000 轮派生 256-bit key，并按当前密码缓存结果，
 * 避免每次请求都重算。换密码 → 派生出新 key → 旧 token 立即失效。
 */
internal object WebAuthKey {
    private const val SALT = "rikkahub-web-jwt-v1"
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256

    @Volatile private var cachedPasswordDigest: ByteArray? = null

    @Volatile private var cachedKey: ByteArray? = null

    @Synchronized
    fun keyFor(password: String): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256").digest(password.toByteArray(Charsets.UTF_8))
        val cached = cachedPasswordDigest
        if (cached != null && cachedKey != null && MessageDigest.isEqual(cached, digest)) {
            return cachedKey!!
        }
        val spec = PBEKeySpec(password.toCharArray(), SALT.toByteArray(Charsets.UTF_8), ITERATIONS, KEY_BITS)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        cachedPasswordDigest = digest
        cachedKey = key
        return key
    }
}
