package mx.edu.orizaba.nahuatlcorpus.collector.platform

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.StoredAccounts
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.TokenStore

/**
 * Session tokens encrypted with AES-256-GCM under a key that never leaves the Android Keystore. The
 * file lives in no-backup storage, so neither the tokens nor the useless ciphertext reach backups.
 * Anything unreadable (key lost after a restore, corrupt file) counts as signed out.
 */
internal class KeystoreTokenStore(context: Context) : TokenStore {
    private val file = File(context.noBackupFilesDir, FILE_NAME)

    @Synchronized
    override fun load(): StoredAccounts? {
        if (!file.isFile) return null
        val plaintext = try {
            val buffer = ByteBuffer.wrap(file.readBytes())
            val iv = ByteArray(buffer.get().toInt()).also(buffer::get)
            val sealed = ByteArray(buffer.remaining()).also(buffer::get)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(sealed).decodeToString()
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: RuntimeException) {
            null
        } catch (_: java.io.IOException) {
            null
        }
        val accounts = plaintext?.let { StoredAccounts.decode(it, onLegacy = ::save) }
        if (accounts == null) Files.deleteIfExists(file.toPath())
        return accounts
    }

    @Synchronized
    override fun save(accounts: StoredAccounts) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.doFinal(StoredAccounts.encode(accounts).encodeToByteArray())
        val iv = cipher.iv
        val bytes = ByteBuffer.allocate(1 + iv.size + sealed.size).put(iv.size.toByte()).put(iv).put(sealed).array()
        val directory = requireNotNull(file.parentFile).toPath()
        Files.createDirectories(directory)
        val temporary = Files.createTempFile(directory, "session-", ".tmp")
        try {
            Files.write(temporary, bytes)
            Files.move(temporary, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val FILE_NAME = "session.bin"
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "collector-session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
