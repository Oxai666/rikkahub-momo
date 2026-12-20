package me.rerere.rikkahub.data.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BackupCryptoTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun file(name: String, content: String): File =
        File(temporary.root, name).also { it.writeText(content) }

    @Test
    fun `encrypt then decrypt round trips`() {
        val plain = file("plain.zip", "hello 备份 \u0000\u0001 二进制")
        val encrypted = File(temporary.root, "enc.zip")
        BackupCrypto.encrypt(plain, encrypted, "hunter2".toCharArray())

        assertTrue(BackupCrypto.isEncrypted(encrypted))
        assertFalse(BackupCrypto.isEncrypted(plain))
        // 密文里不该出现明文
        assertFalse(encrypted.readBytes().toString(Charsets.ISO_8859_1).contains("hello"))

        val out = File(temporary.root, "out.zip")
        BackupCrypto.decrypt(encrypted, out, "hunter2".toCharArray())
        assertTrue(out.readText().startsWith("hello 备份"))
    }

    @Test
    fun `wrong password is rejected and leaves no plaintext`() {
        val plain = file("plain2.zip", "secret api key")
        val encrypted = File(temporary.root, "enc2.zip")
        BackupCrypto.encrypt(plain, encrypted, "right".toCharArray())

        val out = File(temporary.root, "out2.zip")
        assertThrows(BackupCrypto.WrongBackupPasswordException::class.java) {
            BackupCrypto.decrypt(encrypted, out, "wrong".toCharArray())
        }
        assertFalse(out.exists())
    }

    @Test
    fun `plain backup is not treated as encrypted`() {
        val plain = file("legacy.zip", "PK\u0003\u0004 not really encrypted")
        assertFalse(BackupCrypto.isEncrypted(plain))
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(plain, File(temporary.root, "x.zip"), "any".toCharArray())
        }
    }

    @Test
    fun `tampered ciphertext is rejected as wrong password and leaves no output`() {
        val plain = file("plain3.zip", "sensitive payload")
        val encrypted = File(temporary.root, "enc3.zip")
        BackupCrypto.encrypt(plain, encrypted, "right".toCharArray())
        val bytes = encrypted.readBytes()
        bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0xFF).toByte()
        encrypted.writeBytes(bytes)

        val out = File(temporary.root, "out3.zip")
        assertThrows(BackupCrypto.WrongBackupPasswordException::class.java) {
            BackupCrypto.decrypt(encrypted, out, "right".toCharArray())
        }
        assertFalse(out.exists())
    }

    @Test
    fun `empty password is refused on both sides`() {
        val plain = file("p.zip", "x")
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt(plain, File(temporary.root, "e.zip"), CharArray(0))
        }
        val enc = File(temporary.root, "e2.zip")
        BackupCrypto.encrypt(plain, enc, "pw".toCharArray())
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(enc, File(temporary.root, "o.zip"), CharArray(0))
        }
    }
}
