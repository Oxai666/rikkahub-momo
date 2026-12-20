package me.rerere.rikkahub.data.sync

import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 备份包的密码加密。
 *
 * 备份里现在要带 API key / OAuth token / 访问密码这些凭据（[me.rerere.rikkahub.data.datastore.Settings]
 * 里的明文），所以整包用密码加密后再落盘 / 上传：
 *
 * ```
 * [MAGIC 4B "RKBK"][版本 1B = 1][salt 16B][iv 12B][AES-256-GCM 密文（含 16B tag）]
 * ```
 *
 *  - 密钥：PBKDF2WithHmacSHA256(password, salt, 200000 次) → 256 bit
 *  - 加密：AES/GCM/NoPadding，12 字节随机 iv，128 bit tag
 *  - 打开时先看 MAGIC：没有 MAGIC 的是老的明文 zip 备份，仍按老路恢复（不需要密码）
 *  - 密码不对 → GCM 校验失败（AEADBadTagException），报 [WrongBackupPasswordException]
 */
object BackupCrypto {

    private val MAGIC = byteArrayOf(0x52, 0x4B, 0x42, 0x4B) // "RKBK"
    private const val VERSION: Byte = 1
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val ITERATIONS = 200_000
    private const val KEY_BITS = 256

    /** 密码不对 / 备份被改过 */
    class WrongBackupPasswordException : IllegalArgumentException("wrong backup password")

    /** 算上 MAGIC + 版本 + salt + iv 的头长度 */
    private const val HEADER_BYTES = 4 + 1 + SALT_BYTES + IV_BYTES

    /** 这个文件是不是密码加密过的备份（老的明文 zip 没有这个头） */
    fun isEncrypted(file: File): Boolean {
        if (file.length() < HEADER_BYTES) return false
        val head = ByteArray(4)
        DataInputStream(FileInputStream(file)).use { it.readFully(head) }
        return head.contentEquals(MAGIC)
    }

    fun encrypt(zipFile: File, out: File, password: CharArray) {
        require(password.isNotEmpty()) { "backup password must not be empty" }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = deriveKey(password, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        }
        FileOutputStream(out).use { fos ->
            fos.write(MAGIC)
            fos.write(VERSION.toInt())
            fos.write(salt)
            fos.write(iv)
            fos.flush()
            CipherOutputStream(fos, cipher).use { cos ->
                FileInputStream(zipFile).use { input -> input.copyTo(cos) }
            }
        }
    }

    /** 解密到 [out]。密码不对或文件被改过抛 [WrongBackupPasswordException] */
    fun decrypt(input: File, out: File, password: CharArray) {
        require(password.isNotEmpty()) { "backup password must not be empty" }
        val stream = DataInputStream(FileInputStream(input))
        stream.use { dis ->
            val magic = ByteArray(4).also(dis::readFully)
            if (!magic.contentEquals(MAGIC)) throw IllegalArgumentException("not an encrypted backup")
            val version = dis.readByte()
            require(version == VERSION) { "unsupported backup format version: $version" }
            val salt = ByteArray(SALT_BYTES).also(dis::readFully)
            val iv = ByteArray(IV_BYTES).also(dis::readFully)
            val key = deriveKey(password, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            }
            // 不走 CipherInputStream：部分实现会吞掉 doFinal 的 AEADBadTagException，
            // 且会把 I/O 错误一律当成密码不对。这里手动 update + doFinal 校验 tag。
            try {
                FileOutputStream(out).use { fos ->
                    val input = ByteArray(64 * 1024)
                    val plain = ByteArray(64 * 1024 + 32)
                    while (true) {
                        val n = dis.read(input)
                        if (n < 0) break
                        val produced = cipher.update(input, 0, n, plain, 0)
                        if (produced > 0) fos.write(plain, 0, produced)
                    }
                    val last = cipher.doFinal(plain, 0)
                    if (last > 0) fos.write(plain, 0, last)
                    fos.flush()
                }
            } catch (e: AEADBadTagException) {
                out.delete()
                throw WrongBackupPasswordException().also { it.initCause(e) }
            } catch (e: Throwable) {
                out.delete()
                throw e
            }
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
