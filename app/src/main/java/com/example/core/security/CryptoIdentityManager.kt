package com.example.core.security

import java.io.ByteArrayInputStream
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class DeviceCryptoIdentity(
    val peerId: String,
    val keyPair: KeyPair,
    val certificate: X509Certificate,
    val fingerprint: String,
)

class CryptoIdentityManager {
    private val secureRandom = SecureRandom()

    fun generateIdentity(peerId: String): DeviceCryptoIdentity {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val keyPair = generator.generateKeyPair()
        val cert = generateSelfSignedCertificate(peerId, keyPair)
        val fp = computeCertificateFingerprint(cert)
        return DeviceCryptoIdentity(
            peerId = peerId,
            keyPair = keyPair,
            certificate = cert,
            fingerprint = fp,
        )
    }

    fun restoreIdentity(
        peerId: String,
        privateKeyBase64: String,
        publicKeyBase64: String,
        certificateBase64: String,
    ): DeviceCryptoIdentity? {
        return runCatching {
            val keyFactory = KeyFactory.getInstance("EC")
            val privBytes = decodeB64(privateKeyBase64)
            val pubBytes = decodeB64(publicKeyBase64)
            val certBytes = decodeB64(certificateBase64)
            val privateKey: PrivateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(privBytes))
            val publicKey: PublicKey = keyFactory.generatePublic(X509EncodedKeySpec(pubBytes))
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
            val fp = computeCertificateFingerprint(cert)
            DeviceCryptoIdentity(
                peerId = peerId,
                keyPair = KeyPair(publicKey, privateKey),
                certificate = cert,
                fingerprint = fp,
            )
        }.getOrNull()
    }

    fun encodePrivateKey(identity: DeviceCryptoIdentity): String =
        encodeB64(identity.keyPair.private.encoded)

    fun encodePublicKey(identity: DeviceCryptoIdentity): String =
        encodeB64(identity.keyPair.public.encoded)

    fun encodeCertificate(identity: DeviceCryptoIdentity): String =
        encodeB64(identity.certificate.encoded)

    fun generateNonceBase64(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        return encodeB64(bytes)
    }

    fun generateSixDigitPin(): String {
        val code = secureRandom.nextInt(1_000_000)
        return String.format(Locale.US, "%06d", code)
    }

    fun constantTimePinEquals(expected: String, candidate: String?): Boolean {
        if (candidate == null || expected.length != candidate.length) return false
        var diff = 0
        for (i in expected.indices) {
            diff = diff or (expected[i].code xor candidate[i].code)
        }
        return diff == 0
    }

    fun signNonce(privateKey: PrivateKey, nonce: String): String {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey, secureRandom)
        signer.update(nonce.encodeToByteArray())
        return encodeB64(signer.sign())
    }

    fun verifySignature(
        certificate: X509Certificate,
        nonce: String,
        signatureBase64: String,
    ): Boolean {
        return runCatching {
            val sigBytes = decodeB64(signatureBase64)
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(certificate.publicKey)
            verifier.update(nonce.encodeToByteArray())
            verifier.verify(sigBytes)
        }.getOrDefault(false)
    }

    fun computeCertificateFingerprint(certificate: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        return digest.joinToString(":") { byte -> "%02X".format(byte) }
    }

    fun createTlsContext(
        identity: DeviceCryptoIdentity,
        expectedPeerFingerprint: String? = null,
        onPeerCertificateObserved: ((X509Certificate, String) -> Unit)? = null,
    ): SSLContext {
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        keyStore.load(null, null)
        val password = CharArray(0)
        keyStore.setKeyEntry(
            "wifilink",
            identity.keyPair.private,
            password,
            arrayOf(identity.certificate),
        )
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, password)

        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String?) {
                verifyChain(chain)
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
                verifyChain(chain)
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

            private fun verifyChain(chain: Array<out X509Certificate>) {
                val leaf = chain.firstOrNull()
                    ?: throw java.security.cert.CertificateException("Missing peer X.509 certificate")
                leaf.checkValidity()
                val fp = computeCertificateFingerprint(leaf)
                if (expectedPeerFingerprint != null &&
                    !expectedPeerFingerprint.equals(fp, ignoreCase = true)
                ) {
                    throw java.security.cert.CertificateException(
                        "Peer certificate fingerprint mismatch: expected $expectedPeerFingerprint, got $fp"
                    )
                }
                onPeerCertificateObserved?.invoke(leaf, fp)
            }
        }

        val sslContext = runCatching { SSLContext.getInstance("TLSv1.3") }
            .getOrElse { SSLContext.getInstance("TLSv1.2") }
        sslContext.init(kmf.keyManagers, arrayOf<TrustManager>(trustManager), secureRandom)
        return sslContext
    }

    private fun generateSelfSignedCertificate(peerId: String, keyPair: KeyPair): X509Certificate {
        val now = System.currentTimeMillis()
        val notBefore = Date(now - 60_000L)
        val notAfter = Date(now + 10L * 365L * 24L * 60L * 60L * 1000L)

        val serialBytes = ByteArray(16)
        secureRandom.nextBytes(serialBytes)
        serialBytes[0] = (serialBytes[0].toInt() and 0x7F).toByte()
        if (serialBytes[0].toInt() == 0) serialBytes[0] = 1
        val serial = BigInteger(1, serialBytes)

        val dnBytes = encodeCommonName("WiFiLink-${peerId.take(12)}")
        val sigAlgId = derSequence(encodeOid(byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x04, 0x03, 0x02)))

        val tbsBytes = derSequence(
            // [0] EXPLICIT Version v3 (2)
            derTag(0xA0, derInteger(BigInteger.valueOf(2))),
            derInteger(serial),
            sigAlgId,
            dnBytes,
            derSequence(encodeUtcTime(notBefore), encodeUtcTime(notAfter)),
            dnBytes,
            keyPair.public.encoded,
        )

        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(keyPair.private, secureRandom)
        signer.update(tbsBytes)
        val signatureBytes = signer.sign()

        val certBytes = derSequence(
            tbsBytes,
            sigAlgId,
            derBitString(signatureBytes),
        )

        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
    }

    private fun encodeCommonName(cn: String): ByteArray {
        val cnOid = encodeOid(byteArrayOf(0x55, 0x04, 0x03)) // 2.5.4.3
        val utf8 = derTag(0x0C, cn.encodeToByteArray())
        val attr = derSequence(cnOid, utf8)
        val rdn = derTag(0x31, attr)
        return derSequence(rdn)
    }

    private fun encodeUtcTime(date: Date): ByteArray {
        val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return derTag(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
    }

    private fun encodeOid(oidBytes: ByteArray): ByteArray = derTag(0x06, oidBytes)

    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

    private fun derBitString(bytes: ByteArray): ByteArray {
        val out = ByteArray(bytes.size + 1)
        out[0] = 0x00
        System.arraycopy(bytes, 0, out, 1, bytes.size)
        return derTag(0x03, out)
    }

    private fun derSequence(vararg elements: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        for (el in elements) {
            body.write(el)
        }
        return derTag(0x30, body.toByteArray())
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 128 -> out.write(len)
            len <= 0xFF -> {
                out.write(0x81)
                out.write(len)
            }
            len <= 0xFFFF -> {
                out.write(0x82)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write((len shr 16) and 0xFF)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun encodeB64(bytes: ByteArray): String = Base64.encode(bytes)

    @OptIn(ExperimentalEncodingApi::class)
    private fun decodeB64(value: String): ByteArray = Base64.decode(value)
}
