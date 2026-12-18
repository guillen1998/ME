package dev.apkforge.engine

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KeystoreToolsTest {

    private val sample: File? = System.getProperty("apkforge.sampleApk")?.let(::File)?.takeIf { it.isFile }

    @Test
    fun createsUsableKeystore() {
        val tmp = File.createTempFile("kstore", ".p12").apply { delete() }
        val created = KeystoreTools.create(
            out = tmp,
            alias = "mykey",
            storePass = "forge123",
            cn = "ApkForge Test",
            org = "ApkForge",
            years = 30,
        )
        try {
            assertTrue(tmp.isFile && tmp.length() > 0, "keystore escrito")
            assertEquals(listOf("mykey"), KeystoreTools.aliases(tmp, "forge123"))
            assertTrue(created.cert.sha256.length >= 2, "huella sha256 presente")
            println("SUBJECT=${created.cert.subject}")
            println("SHA256=${created.cert.sha256}")
            println("VALID_UNTIL=${created.cert.validUntil}")

            val apk = sample ?: run {
                println("(sin apkforge.sampleApk: salto la prueba de firma real)")
                return
            }
            val signed = File.createTempFile("signed", ".apk").apply { delete() }
            ApkSigning.sign(
                input = apk,
                output = signed,
                config = SigningConfig.Keystore(tmp, "forge123", "mykey", "forge123", "PKCS12"),
            )
            val fp = ApkSigning.fingerprintOf(signed)
            assertTrue(fp != null, "APK firmado y verificable por apksig")
            assertEquals(created.cert.sha256, fp!!.sha256, "la firma del APK coincide con el keystore creado")
            println("APK SIGNED OK, sha256=${fp.sha256}")
            signed.delete()
        } finally {
            tmp.delete()
        }
    }
}
