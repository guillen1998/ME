package dev.apkforge.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Gestor de firmas al estilo MT Manager, pero sin PC.
 *
 * - Crea un keystore PKCS#12 real (clave RSA + certificado X.509 autofirmado)
 *   SIN dependencias extra: el certificado se arma con un mini-codificador DER
 *   propio. Así no engordamos la APK con BouncyCastle (~9 MB).
 * - PKCS#12 lo escribe el propio Android (KeyStore.getInstance("PKCS12")).
 * - El keystore resultante se puede usar tal cual en [SigningConfig.Keystore]
 *   para firmar, y también en Android Studio / apksigner / jarsigner.
 */
object KeystoreTools {

    data class CreatedKeystore(
        val file: File,
        val alias: String,
        val cert: CertInfoView,
    )

    /** Igual que [ApkSigning.CertInfo] pero expuesto aquí para la UI. */
    data class CertInfoView(
        val subject: String,
        val sha256: String,
        val sha1: String,
        val md5: String,
        val validUntil: String,
    )

    /**
     * Crea un keystore PKCS#12 firmable.
     *
     * @param out        archivo destino (.p12 / .jks / .keystore, da igual la extensión)
     * @param alias      nombre de la entrada (p.ej. "mykey")
     * @param storePass  contraseña del almacén
     * @param keyPass    contraseña de la clave (por defecto = storePass, como pide Android Studio)
     * @param cn         nombre común / tu nombre o el de la app
     * @param org        organización (opcional)
     * @param years      validez en años (por defecto 30, lo que exige Google Play)
     * @param keySize    tamaño de clave RSA (2048 recomendado)
     */
    fun create(
        out: File,
        alias: String = "apkforge",
        storePass: String,
        keyPass: String = storePass,
        cn: String,
        org: String? = null,
        years: Int = 30,
        keySize: Int = 2048,
    ): CreatedKeystore {
        require(alias.isNotBlank()) { "El alias no puede estar vacío." }
        require(storePass.length >= 6) { "La contraseña debe tener al menos 6 caracteres." }
        require(cn.isNotBlank()) { "El nombre (CN) no puede estar vacío." }
        require(years in 1..999) { "Validez fuera de rango." }

        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(keySize, SecureRandom()) }
        val kp = kpg.generateKeyPair()

        val notBefore = Date(System.currentTimeMillis() - 24L * 3600 * 1000) // 1 día de margen
        val notAfter = Date(notBefore.time + years * 365L * 24 * 3600 * 1000)
        val dn = buildList {
            add(OID_CN to cn)
            if (!org.isNullOrBlank()) add(OID_O to org)
        }
        val cert = selfSignedCert(kp.public.encoded, kp.private, dn, notBefore, notAfter)

        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry(alias, kp.private, keyPass.toCharArray(), arrayOf(cert))
        out.parentFile?.mkdirs()
        out.outputStream().use { ks.store(it, storePass.toCharArray()) }

        return CreatedKeystore(
            file = out,
            alias = alias,
            cert = CertInfoView(
                subject = cert.subjectX500Principal.name,
                sha256 = hex(digest(cert.encoded, "SHA-256")),
                sha1 = hex(digest(cert.encoded, "SHA-1")),
                md5 = hex(digest(cert.encoded, "MD5")),
                validUntil = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cert.notAfter),
            ),
        )
    }

    /** Lista los alias de un keystore (para elegir cuál usar al firmar). */
    fun aliases(file: File, storePass: String, type: String = "PKCS12"): List<String> {
        val ks = KeyStore.getInstance(type)
        file.inputStream().use { ks.load(it, storePass.toCharArray()) }
        return ks.aliases().toList()
    }

    // ---------------------------------------------------------------------
    // Certificado X.509 autofirmado, codificado a mano en DER (sin libs).
    // ---------------------------------------------------------------------

    private val OID_CN = byteArrayOf(0x55, 0x04, 0x03)       // 2.5.4.3  commonName
    private val OID_O = byteArrayOf(0x55, 0x04, 0x0A)        // 2.5.4.10 organizationName
    // 1.2.840.113549.1.1.11 sha256WithRSAEncryption
    private val OID_SHA256_RSA = byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)

    private fun selfSignedCert(
        spki: ByteArray,            // SubjectPublicKeyInfo ya en DER (publicKey.encoded)
        privateKey: java.security.PrivateKey,
        dn: List<Pair<ByteArray, String>>,
        notBefore: Date,
        notAfter: Date,
    ): X509Certificate {
        val name = der(TAG_SEQ, dn.joinToByteArray { (oid, value) ->
            der(TAG_SET, der(TAG_SEQ, der(TAG_OID, oid) + der(TAG_UTF8, value.toByteArray(Charsets.UTF_8))))
        })
        val sigAlg = der(TAG_SEQ, der(TAG_OID, OID_SHA256_RSA) + der(TAG_NULL, ByteArray(0)))
        val validity = der(TAG_SEQ, time(notBefore) + time(notAfter))
        // serial: positivo, aleatorio de 64 bits
        val serialBytes = ByteArray(8).also { SecureRandom().nextBytes(it); it[0] = (it[0].toInt() and 0x7F).toByte() }
        val serial = der(TAG_INT, serialBytes)
        val version = der(0xA0, der(TAG_INT, byteArrayOf(0x02))) // [0] EXPLICIT v3(=2)

        val tbs = der(TAG_SEQ, version + serial + sigAlg + name + validity + name + spki)

        val signer = Signature.getInstance("SHA256withRSA").apply { initSign(privateKey) }
        signer.update(tbs)
        val sigValue = der(TAG_BITSTR, byteArrayOf(0x00) + signer.sign())

        val certDer = der(TAG_SEQ, tbs + sigAlg + sigValue)
        return CertificateFactory.getInstance("X.509").generateCertificate(certDer.inputStream()) as X509Certificate
    }

    // --- DER helpers ---
    private const val TAG_SEQ = 0x30
    private const val TAG_SET = 0x31
    private const val TAG_INT = 0x02
    private const val TAG_BITSTR = 0x03
    private const val TAG_OID = 0x06
    private const val TAG_NULL = 0x05
    private const val TAG_UTF8 = 0x0C
    private const val TAG_UTCTIME = 0x17
    private const val TAG_GENTIME = 0x18

    private fun der(tag: Int, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = value.size
        if (len < 0x80) {
            out.write(len)
        } else {
            val lenBytes = BigInteger.valueOf(len.toLong()).toByteArray().let { if (it[0].toInt() == 0) it.copyOfRange(1, it.size) else it }
            out.write(0x80 or lenBytes.size)
            out.write(lenBytes)
        }
        out.write(value)
        return out.toByteArray()
    }

    /** UTCTime antes de 2050, GeneralizedTime desde 2050 (regla RFC 5280). */
    private fun time(d: Date): ByteArray {
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { time = d }
        val year = cal.get(java.util.Calendar.YEAR)
        return if (year < 2050) {
            val f = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            der(TAG_UTCTIME, f.format(d).toByteArray(Charsets.US_ASCII))
        } else {
            val f = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            der(TAG_GENTIME, f.format(d).toByteArray(Charsets.US_ASCII))
        }
    }

    private fun digest(data: ByteArray, alg: String): ByteArray =
        java.security.MessageDigest.getInstance(alg).digest(data)

    private fun hex(b: ByteArray): String = b.joinToString(":") { "%02X".format(it) }

    private inline fun <T> List<T>.joinToByteArray(sel: (T) -> ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (e in this) out.write(sel(e))
        return out.toByteArray()
    }
}
