package mx.edu.orizaba.nahuatlcorpus.collector.platform

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import mx.edu.orizaba.nahuatlcorpus.collector.data.auth.DeviceSigner

internal class AndroidDeviceSigner(context: Context) : DeviceSigner {
    override val deviceId by lazy {
        val file = AtomicFile(File(context.noBackupFilesDir, "device-id"))
        if (file.baseFile.exists()) UUID.fromString(file.readFully().decodeToString()).toString()
        else {
            val id = UUID.randomUUID().toString()
            val stream = file.startWrite()
            try {
                stream.write(id.encodeToByteArray())
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
            id
        }
    }

    override val name = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80)

    private val entry by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "tepetl-device"
        if (!store.containsAlias(alias)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build())
                generateKeyPair()
            }
        }
        store.getEntry(alias, null) as KeyStore.PrivateKeyEntry
    }

    override val publicKey: ByteArray get() = entry.certificate.publicKey.encoded

    override fun sign(message: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(entry.privateKey)
        update(message)
        sign()
    }
}
