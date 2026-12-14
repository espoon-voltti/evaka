// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.EnivelEnv
import evaka.core.Sensitive
import java.io.IOException
import java.math.BigInteger
import java.net.URI
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.module.kotlin.jacksonMapperBuilder

class EnivelHttpClientTlsTest {
    private val server = MockWebServer()
    private val jsonMapper = jacksonMapperBuilder().build()

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @ParameterizedTest
    @ValueSource(strings = ["EC", "RSA"])
    fun `the client authenticates with the certificate and key from its PEMs`(
        keyAlgorithm: String,
    ) {
        val clientIdentity = Identity.selfSigned(keyAlgorithm, "CN=evaka-enivel-test-client")
        val client = certificateModeClient(clientIdentity)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"known":[]}"""))

        assertEquals(emptySet(), client.getKnownChildren(listOf(Sensitive("010118A9996"))))
        assertEquals(
            listOf(clientIdentity.certificate),
            server.takeRequest().handshake!!.peerCertificates,
        )
    }

    @Test
    fun `certificate mode does not send the dev header`() {
        val client = certificateModeClient(Identity.selfSigned("EC", "CN=evaka-enivel-test-client"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"known":[]}"""))

        assertEquals(emptySet(), client.getKnownChildren(listOf(Sensitive("010118A9996"))))
        assertNull(server.takeRequest().getHeader("X-Enivel-Dev-Source"))
    }

    @Test
    fun `a server certificate that is not trusted is refused before anything is sent`() {
        val client =
            certificateModeClient(
                Identity.selfSigned("EC", "CN=evaka-enivel-test-client"),
                trusted =
                    Identity.selfSigned("RSA", "CN=localhost", forLocalhost = true).certificate,
            )

        assertRefused<SSLHandshakeException>(client)
    }

    @Test
    fun `a server certificate for another host is refused before anything is sent`() {
        val client =
            certificateModeClient(
                Identity.selfSigned("EC", "CN=evaka-enivel-test-client"),
                serverIdentity = Identity.selfSigned("RSA", "CN=enivel.example.com"),
            )

        assertRefused<SSLPeerUnverifiedException>(client)
    }

    private inline fun <reified T : SSLException> assertRefused(client: EnivelHttpClient) {
        val exception =
            assertThrows<IOException> {
                val _ = client.getKnownChildren(listOf(Sensitive("010118A9996")))
            }
        // OkHttp goes on to localhost's other address, where nothing listens, and throws that
        // failure with the TLS one suppressed
        assertTrue((listOf(exception) + exception.suppressed).any { it is T })
        assertEquals(0, server.requestCount)
    }

    /**
     * Starts [server] with [serverIdentity] to require [clientIdentity]'s certificate, and returns
     * a client that uses that certificate and trusts [trusted].
     */
    private fun certificateModeClient(
        clientIdentity: Identity,
        serverIdentity: Identity = Identity.selfSigned("RSA", "CN=localhost", forLocalhost = true),
        trusted: X509Certificate = serverIdentity.certificate,
    ): EnivelHttpClient {
        server.useHttps(
            serverIdentity.sslContext(trusting = clientIdentity.certificate).socketFactory,
            tunnelProxy = false,
        )
        server.requireClientAuth()
        server.start()
        val env =
            EnivelEnv(
                url = server.url("/api/").toUri(),
                clientCertificatePem = clientIdentity.certificatePem(),
                clientKeyPem = Sensitive(clientIdentity.privateKeyPem()),
            )
        return EnivelHttpClient(env, jsonMapper, trustManager(trusted))
    }

    @Test
    fun `a PKCS#1 key is refused with a clear message`() {
        val identity = Identity.selfSigned("RSA", "CN=evaka-enivel-test-client")
        val env =
            EnivelEnv(
                url = URI.create("https://enivel.example.com/api/"),
                clientCertificatePem = identity.certificatePem(),
                clientKeyPem =
                    Sensitive(
                        identity
                            .privateKeyPem()
                            .replace("BEGIN PRIVATE KEY", "BEGIN RSA PRIVATE KEY")
                            .replace("END PRIVATE KEY", "END RSA PRIVATE KEY"),
                    ),
            )

        val exception =
            assertThrows<IllegalArgumentException> {
                val _ = EnivelHttpClient(env, jsonMapper)
            }

        assertEquals(
            "The eNivel client key must be an unencrypted PKCS#8 PEM (BEGIN PRIVATE KEY)",
            exception.message,
        )
    }

    private class Identity(val keyPair: KeyPair, val certificate: X509Certificate) {
        fun certificatePem() = pem("CERTIFICATE", certificate.encoded)

        fun privateKeyPem() = pem("PRIVATE KEY", keyPair.private.encoded)

        fun sslContext(trusting: X509Certificate): SSLContext {
            val password = "test".toCharArray()
            val keyStore =
                KeyStore.getInstance("PKCS12").also {
                    it.load(null, null)
                    it.setKeyEntry("server", keyPair.private, password, arrayOf(certificate))
                }
            val keyManagers =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                    .also { it.init(keyStore, password) }
                    .keyManagers
            return SSLContext.getInstance("TLS").also {
                it.init(keyManagers, arrayOf(trustManager(trusting)), null)
            }
        }

        companion object {
            fun selfSigned(
                keyAlgorithm: String,
                subject: String,
                forLocalhost: Boolean = false,
            ): Identity {
                val keyPair =
                    when (keyAlgorithm) {
                        "EC" ->
                            KeyPairGenerator.getInstance("EC")
                                .apply { initialize(ECGenParameterSpec("secp256r1")) }
                                .generateKeyPair()
                        else ->
                            KeyPairGenerator.getInstance("RSA")
                                .apply { initialize(2048) }
                                .generateKeyPair()
                    }
                val now = Date()
                val builder =
                    JcaX509v3CertificateBuilder(
                        X500Name(subject),
                        BigInteger.ONE,
                        now,
                        Date(now.time + 86_400_000),
                        X500Name(subject),
                        keyPair.public,
                    )
                if (forLocalhost) {
                    builder.addExtension(
                        Extension.subjectAlternativeName,
                        false,
                        GeneralNames(
                            arrayOf(
                                GeneralName(GeneralName.dNSName, "localhost"),
                                GeneralName(GeneralName.iPAddress, "127.0.0.1"),
                            ),
                        ),
                    )
                }
                val signer =
                    JcaContentSignerBuilder(
                            if (keyAlgorithm == "EC") "SHA256withECDSA" else "SHA256withRSA",
                        )
                        .build(keyPair.private)
                val certificate =
                    JcaX509CertificateConverter().getCertificate(builder.build(signer))
                return Identity(keyPair, certificate)
            }
        }
    }
}

private fun trustManager(certificate: X509Certificate): X509TrustManager {
    val trustStore =
        KeyStore.getInstance("PKCS12").also {
            it.load(null, null)
            it.setCertificateEntry("trusted", certificate)
        }
    return TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .also { it.init(trustStore) }
        .trustManagers
        .filterIsInstance<X509TrustManager>()
        .single()
}

private fun pem(type: String, der: ByteArray): String =
    "-----BEGIN $type-----\n" +
        Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) +
        "\n-----END $type-----\n"
