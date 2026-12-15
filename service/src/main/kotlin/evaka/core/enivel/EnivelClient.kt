// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.EnivelEnv
import evaka.core.Sensitive
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.PersonId
import evaka.core.shared.utils.headerInterceptor
import evaka.core.varda.ensureTrailingSlash
import java.net.URI
import java.security.KeyFactory
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.time.LocalDate
import java.util.Base64
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

data class EnivelDocumentMetadata(
    val socialSecurityNumber: Sensitive<String>,
    val title: String,
    val documentDate: LocalDate,
)

enum class EnivelPutResult {
    STORED,
    STUDENT_NOT_KNOWN,
    IDENTIFIER_IN_USE,
}

/**
 * Thrown for an unexpected HTTP status, or a 409 whose problem type is missing or not one of the
 * documented ones. Carries only the status and the problem type and title.
 */
class EnivelClientException(val status: Int, val problemType: String?, problemTitle: String?) :
    RuntimeException(
        "eNivel responded with status $status" +
            (problemType?.let { ", type $it" } ?: "") +
            (problemTitle?.let { ", title $it" } ?: ""),
    )

interface EnivelClient {
    /**
     * The subset of [ssns], as the caller passed them, that eNivel knows. At most 1000 per call.
     */
    fun getKnownChildren(ssns: List<Sensitive<String>>): Set<Sensitive<String>>

    fun putStudent(sourceStudentId: PersonId, student: EnivelStudent): EnivelPutResult

    fun putDocument(
        sourceDocumentId: ChildDocumentId,
        metadata: EnivelDocumentMetadata,
        pdf: ByteArray,
    ): EnivelPutResult
}

private val jsonMediaType = "application/json".toMediaType()
private val pdfMediaType = "application/pdf".toMediaType()

private const val DEV_SOURCE_HEADER = "X-Enivel-Dev-Source"

/**
 * Pushes to eNivel over mutual TLS, or to a local eNivel with the development source header. IO
 * errors propagate; unexpected statuses throw.
 */
class EnivelHttpClient
internal constructor(
    baseUrl: URI,
    private val jsonMapper: JsonMapper,
    private val httpClient: OkHttpClient,
) : EnivelClient {
    constructor(
        env: EnivelEnv,
        jsonMapper: JsonMapper,
    ) : this(env, jsonMapper, systemTrustManager())

    /** Trusts the eNivel server certificates that [trustManager] trusts. */
    internal constructor(
        env: EnivelEnv,
        jsonMapper: JsonMapper,
        trustManager: X509TrustManager,
    ) : this(env.url, jsonMapper, enivelHttpClient(env, trustManager))

    private val baseUrl: HttpUrl = baseUrl.ensureTrailingSlash().toString().toHttpUrl()

    override fun getKnownChildren(ssns: List<Sensitive<String>>): Set<Sensitive<String>> {
        val request =
            Request.Builder()
                .url(baseUrl.resolve("known-students")!!)
                .post(
                    jsonMapper
                        .writeValueAsString(
                            mapOf("socialSecurityNumbers" to ssns.map { it.inStoredForm() }),
                        )
                        .toRequestBody(jsonMediaType),
                )
                .build()
        return httpClient.newCall(request).execute().use { response ->
            if (response.code != 200) throw exceptionFor(response)
            // The parse error is not kept as the cause: its message can quote the body
            val body =
                try {
                    jsonMapper.readTree(response.body.string())
                } catch (_: JacksonException) {
                    null
                }
            val known =
                body?.get("known")?.takeIf { it.isArray }
                    ?: error("eNivel's known-students response has no \"known\" array")
            val knownInStoredForm =
                known.values().filter { it.isString }.map { it.asString() }.toSet()
            ssns.filter { it.inStoredForm().value in knownInStoredForm }.toSet()
        }
    }

    override fun putStudent(sourceStudentId: PersonId, student: EnivelStudent): EnivelPutResult =
        put(
            baseUrl.resolve("students/$sourceStudentId")!!,
            jsonMapper
                .writeValueAsString(
                    student.copy(
                        socialSecurityNumber = student.socialSecurityNumber.inStoredForm(),
                    ),
                )
                .toRequestBody(jsonMediaType),
        )

    override fun putDocument(
        sourceDocumentId: ChildDocumentId,
        metadata: EnivelDocumentMetadata,
        pdf: ByteArray,
    ): EnivelPutResult =
        put(
            baseUrl.resolve("documents/$sourceDocumentId")!!,
            MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "metadata",
                    null,
                    jsonMapper
                        .writeValueAsString(
                            metadata.copy(
                                socialSecurityNumber = metadata.socialSecurityNumber.inStoredForm(),
                            ),
                        )
                        .toRequestBody(jsonMediaType),
                )
                .addFormDataPart("file", "$sourceDocumentId.pdf", pdf.toRequestBody(pdfMediaType))
                .build(),
        )

    private fun put(url: HttpUrl, body: RequestBody): EnivelPutResult =
        httpClient.newCall(Request.Builder().url(url).put(body).build()).execute().use { response ->
            when (response.code) {
                200,
                201,
                204 -> EnivelPutResult.STORED
                409 -> {
                    val problem = problemOf(response)
                    when {
                        problem.type == null ->
                            throw EnivelClientException(409, null, problem.title)
                        problem.type.endsWith("/student-not-known") ->
                            EnivelPutResult.STUDENT_NOT_KNOWN
                        problem.type.endsWith("/social-security-number-in-use") ->
                            EnivelPutResult.IDENTIFIER_IN_USE
                        else -> throw EnivelClientException(409, problem.type, problem.title)
                    }
                }
                else -> throw exceptionFor(response)
            }
        }

    private fun exceptionFor(response: Response): EnivelClientException {
        val problem = problemOf(response)
        return EnivelClientException(response.code, problem.type, problem.title)
    }

    private data class Problem(val type: String?, val title: String?)

    private fun problemOf(response: Response): Problem =
        try {
            val problem = jsonMapper.readTree(response.body.string())
            Problem(
                type = problem["type"]?.takeIf { it.isString }?.asString(),
                title = problem["title"]?.takeIf { it.isString }?.asString(),
            )
        } catch (_: JacksonException) {
            Problem(type = null, title = null)
        }
}

private fun Sensitive<String>.inStoredForm(): Sensitive<String> =
    Sensitive(value.trim().uppercase())

private fun systemTrustManager(): X509TrustManager =
    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .also { it.init(null as KeyStore?) }
        .trustManagers
        .filterIsInstance<X509TrustManager>()
        .first()

private fun enivelHttpClient(env: EnivelEnv, trustManager: X509TrustManager): OkHttpClient =
    when {
        env.devSource != null -> devSourceClient(env.devSource)
        env.clientCertificatePem != null && env.clientKeyPem != null ->
            mutualTlsClient(env.clientCertificatePem, env.clientKeyPem.value, trustManager)
        else -> error("The eNivel environment has neither a dev source nor a client certificate")
    }

private fun devSourceClient(devSource: String): OkHttpClient =
    enivelOkHttpClientBuilder()
        .addInterceptor(headerInterceptor(DEV_SOURCE_HEADER, devSource))
        .build()

private fun mutualTlsClient(
    certificatePem: String,
    keyPem: String,
    trustManager: X509TrustManager,
): OkHttpClient {
    val password = CharArray(0)
    val keyStore = pemKeyStore(certificatePem, keyPem, password)
    val keyManagers =
        KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .also { it.init(keyStore, password) }
            .keyManagers
    val sslContext =
        SSLContext.getInstance("TLS").also { it.init(keyManagers, arrayOf(trustManager), null) }
    return enivelOkHttpClientBuilder()
        .sslSocketFactory(sslContext.socketFactory, trustManager)
        // Without this OkHttp would also talk cleartext to an http address
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
        .build()
}

internal fun enivelOkHttpClientBuilder(): OkHttpClient.Builder =
    OkHttpClient.Builder()
        .connectTimeout(Duration.ofMinutes(1))
        .readTimeout(Duration.ofMinutes(1))
        .writeTimeout(Duration.ofMinutes(1))
        // A redirected PUT must never be reported as stored or re-sent
        .followRedirects(false)
        .followSslRedirects(false)

private fun pemKeyStore(certificatePem: String, keyPem: String, password: CharArray): KeyStore {
    val certificates =
        CertificateFactory.getInstance("X.509")
            .generateCertificates(certificatePem.byteInputStream())
    require(certificates.isNotEmpty()) { "The eNivel client certificate PEM holds no certificate" }
    val base64 =
        keyPem
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .filterNot { it.isWhitespace() }
    require(base64.isNotEmpty() && "-----" !in base64) {
        "The eNivel client key must be an unencrypted PKCS#8 PEM (BEGIN PRIVATE KEY)"
    }
    val spec = PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64))
    val key =
        listOf("EC", "RSA").firstNotNullOfOrNull { algorithm ->
            runCatching { KeyFactory.getInstance(algorithm).generatePrivate(spec) }.getOrNull()
        } ?: throw IllegalArgumentException("The eNivel client key is not an EC or RSA PKCS#8 key")
    return KeyStore.getInstance("PKCS12").also {
        it.load(null, null)
        it.setKeyEntry("client", key, password, certificates.toTypedArray())
    }
}
