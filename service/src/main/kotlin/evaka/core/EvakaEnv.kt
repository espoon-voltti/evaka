// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core

import com.fasterxml.jackson.annotation.JsonValue
import evaka.core.daycare.domain.Language
import evaka.core.emailclient.FromAddress
import evaka.core.nekku.NekkuOrderFreeze
import evaka.core.shared.ServiceNeedOptionId
import evaka.core.shared.async.AsyncJobPool
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.Rectangle
import evaka.core.shared.job.JobSchedule
import evaka.core.shared.job.Nightly
import evaka.core.shared.job.ScheduledJobSettings
import io.github.oshai.kotlinlogging.KotlinLogging
import java.net.URI
import java.security.KeyStore
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID
import kotlin.reflect.jvm.javaType
import kotlin.reflect.typeOf
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.core.ResolvableType
import org.springframework.core.env.Environment
import org.springframework.core.io.UrlResource

/**
 * A type-safe configuration parsed from environment variables / other property sources supported by
 * Spring Boot by default
 */
data class EvakaEnv(
    val koskiEnabled: Boolean,
    val sfiEnabled: Boolean,
    val vtjEnabled: Boolean,
    val vtjMockUrl: String,
    val vtjMutpaMode: VtjMutpaMode,
    val webPushEnabled: Boolean,
    val jamixEnabled: Boolean,
    val aromiEnabled: Boolean,
    val archivalEnabled: Boolean,
    val nekkuEnabled: Boolean,
    val enivelEnabled: Boolean,
    val forceUnpublishDocumentTemplateEnabled: Boolean,
    val allowSfiAdmins: Boolean,
    val asyncJobRunnerDisabled: Boolean,
    val frontendBaseUrlFi: String,
    val frontendBaseUrlSv: String,
    val feeDecisionMinDate: LocalDate,
    val maxAttachmentsPerUser: Int,
    val mockClock: Boolean,
    val nrOfDaysFeeDecisionCanBeSentInAdvance: Long,
    val nrOfDaysVoucherValueDecisionCanBeSentInAdvance: Long,
    val plannedAbsenceEnabledForHourBasedServiceNeeds: Boolean,
    val personAddressEnvelopeWindowPosition: Rectangle,
    val replacementInvoicesStart: YearMonth?,
    val passwordBlacklistDirectory: String?,
    val placementToolServiceNeedOptionId: ServiceNeedOptionId?,
    val newBrowserLoginEmailEnabled: Boolean,
    val webAuthnRpId: String?,
    val webAuthnOrigin: String?,
    val staffAttendanceDriftMinutes: Duration,
    val decisionReasoningGenericRemovalEnabled: Boolean,
    val decisionReasoningEnabled: Boolean,
    val mcpServerEnabled: Boolean,
) {
    companion object {
        fun fromEnvironment(env: Environment): EvakaEnv {
            Nightly.configureNightlyTime(
                env.lookup<String?>("evaka.nightly_job_run_time")?.let { LocalTime.parse(it) }
                    ?: LocalTime.of(0, 10),
            )
            return EvakaEnv(
                koskiEnabled = env.lookup("evaka.integration.koski.enabled") ?: false,
                sfiEnabled = env.lookup("evaka.integration.sfi.enabled") ?: false,
                vtjEnabled = env.lookup("evaka.integration.vtj.enabled") ?: false,
                vtjMockUrl =
                    env.lookup("evaka.integration.vtj.mock_url") ?: "http://localhost:9090",
                vtjMutpaMode = env.lookup("evaka.integration.vtj.dvv_mode") ?: VtjMutpaMode.OFF,
                webPushEnabled = env.lookup("evaka.web_push.enabled") ?: false,
                jamixEnabled = env.lookup("evaka.integration.jamix.enabled") ?: false,
                aromiEnabled = env.lookup("evaka.integration.aromi.enabled") ?: false,
                archivalEnabled =
                    env.lookup("evaka.integration.archival.enabled")
                        ?: env.lookup("evaka.integration.sarma.enabled")
                        ?: false,
                nekkuEnabled = env.lookup("evaka.integration.nekku.enabled") ?: false,
                enivelEnabled = env.lookup("evaka.integration.enivel.enabled") ?: false,
                forceUnpublishDocumentTemplateEnabled =
                    env.lookup("evaka.not_for_prod.force_unpublish_document_template_enabled")
                        ?: false,
                allowSfiAdmins = env.lookup("evaka.not_for_prod.allow_sfi_admins") ?: false,
                asyncJobRunnerDisabled =
                    env.lookup("evaka.async_job_runner.disable_runner") ?: false,
                frontendBaseUrlFi = env.lookup("evaka.frontend.base_url.fi"),
                frontendBaseUrlSv = env.lookup("evaka.frontend.base_url.sv"),
                feeDecisionMinDate =
                    LocalDate.parse(env.lookup<String>("evaka.fee_decision.min_date")),
                maxAttachmentsPerUser = env.lookup("evaka.max_attachments_per_user"),
                mockClock = env.lookup("evaka.clock.mock") ?: false,
                nrOfDaysFeeDecisionCanBeSentInAdvance =
                    env.lookup("evaka.fee_decision.days_in_advance") ?: 0,
                nrOfDaysVoucherValueDecisionCanBeSentInAdvance =
                    env.lookup("evaka.voucher_value_decision.days_in_advance") ?: 0,
                plannedAbsenceEnabledForHourBasedServiceNeeds =
                    env.lookup("evaka.planned_absence.enabled_for_hour_based_service_needs")
                        ?: false,
                personAddressEnvelopeWindowPosition =
                    env.lookup<String?>("evaka.person_address_envelope_window_position")?.let {
                        Rectangle.fromString(it)
                    } ?: Rectangle.iPostWindowPosition,
                replacementInvoicesStart =
                    env.lookup<String?>("evaka.replacement_invoices_start")?.let {
                        YearMonth.parse(it)
                    },
                passwordBlacklistDirectory = env.lookup("evaka.password_blacklist_directory"),
                placementToolServiceNeedOptionId =
                    env.lookup<String?>("evaka.placement_tool.service_need_option_id")?.let {
                        ServiceNeedOptionId(UUID.fromString(it))
                    },
                newBrowserLoginEmailEnabled =
                    env.lookup("evaka.new_browser_login_email.enabled") ?: false,
                webAuthnRpId = env.lookup("evaka.webauthn.rp_id"),
                webAuthnOrigin = env.lookup("evaka.webauthn.origin"),
                staffAttendanceDriftMinutes =
                    Duration.ofMinutes(
                        env.lookup("evaka.integration.staff_attendance_drift_minutes") ?: 5,
                    ),
                decisionReasoningGenericRemovalEnabled =
                    env.lookup("evaka.decision_reasoning.generic_removal_enabled") ?: false,
                decisionReasoningEnabled = env.lookup("evaka.decision_reasoning.enabled") ?: false,
                mcpServerEnabled = env.activeProfiles.contains("enable_mcp"),
            )
        }
    }
}

data class JwtEnv(val publicKeysUrl: URI) {
    companion object {
        fun fromEnvironment(env: Environment) =
            JwtEnv(publicKeysUrl = env.lookup("evaka.jwt.public_keys_url"))
    }
}

data class WebPushEnv(
    val vapidPrivateKey: Sensitive<String>,
    /** Allows plain http endpoints and endpoints in internal networks, for tests only */
    val allowInsecureEndpoints: Boolean,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            WebPushEnv(
                vapidPrivateKey = Sensitive(env.lookup("evaka.web_push.vapid_private_key")),
                allowInsecureEndpoints =
                    env.lookup("evaka.web_push.allow_insecure_endpoints") ?: false,
            )
    }
}

data class DatabaseEnv(
    val url: String,
    val username: String,
    val password: Sensitive<String>,
    val flywayUsername: String,
    val flywayPassword: Sensitive<String>,
    val flywayLocations: List<String>,
    val flywayIgnoreFutureMigrations: Boolean,
    val leakDetectionThreshold: Long,
    val defaultStatementTimeout: Duration,
    val maximumPoolSize: Int,
    val logSql: Boolean,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            DatabaseEnv(
                url = env.lookup("evaka.database.url"),
                username = env.lookup("evaka.database.username"),
                password = Sensitive(env.lookup("evaka.database.password")),
                flywayUsername = env.lookup("evaka.database.flyway.username"),
                flywayPassword = Sensitive(env.lookup("evaka.database.flyway.password")),
                flywayLocations =
                    env.lookup("evaka.database.flyway.locations") ?: listOf("db/migration"),
                flywayIgnoreFutureMigrations =
                    env.lookup("evaka.database.flyway.ignore-future-migrations") ?: true,
                leakDetectionThreshold = env.lookup("evaka.database.leak_detection_threshold") ?: 0,
                defaultStatementTimeout =
                    env.lookup("evaka.database.default_statement_timeout")
                        ?: Duration.ofSeconds(60),
                maximumPoolSize = env.lookup("evaka.database.maximum_pool_size") ?: 10,
                logSql = env.lookup("evaka.database.log_sql") ?: false,
            )
    }
}

data class EmailEnv(
    val enabled: Boolean,
    val whitelist: List<Regex>?,
    val awsRegion: String?,
    val senderAddress: String,
    val senderAddressArn: String?,
    val senderNameFi: String,
    val senderNameSv: String,
    val subjectPostfix: String?,
) {
    fun sender(language: Language): FromAddress =
        when (language) {
            Language.sv -> FromAddress("$senderNameSv <$senderAddress>", senderAddressArn)
            else -> FromAddress("$senderNameFi <$senderAddress>", senderAddressArn)
        }

    companion object {
        private fun getLegacyPostfix(): String? =
            when (val volttiEnv = System.getenv("VOLTTI_ENV")) {
                "prod",
                null -> null

                else -> volttiEnv
            }

        fun fromEnvironment(env: Environment) =
            EmailEnv(
                enabled = env.lookup("evaka.email.enabled") ?: false,
                whitelist = env.lookup<List<String>?>("evaka.email.whitelist")?.map(::Regex),
                awsRegion = env.lookup("evaka.email.region"),
                senderAddress = env.lookup("evaka.email.sender_address"),
                senderAddressArn = env.lookup("evaka.email.sender_address_arn"),
                senderNameFi = env.lookup("evaka.email.sender_name.fi"),
                senderNameSv = env.lookup("evaka.email.sender_name.sv"),
                subjectPostfix = env.lookup("evaka.email.subject_postfix") ?: getLegacyPostfix(),
            )
    }
}

data class BucketEnv(
    val localS3Url: URI,
    val localS3AccessKeyId: String,
    val localS3SecretAccessKey: String,
    val proxyThroughNginx: Boolean,
    val data: String,
    val attachments: String,
    val decisions: String,
    val feeDecisions: String,
    val voucherValueDecisions: String,
) {
    fun allBuckets() = listOf(data, attachments, decisions, feeDecisions, voucherValueDecisions)

    companion object {
        fun fromEnvironment(env: Environment) =
            BucketEnv(
                localS3Url = env.lookup("evaka.local_s3.url"),
                localS3AccessKeyId = env.lookup("evaka.local_s3.access_key_id"),
                localS3SecretAccessKey = env.lookup("evaka.local_s3.secret_access_key"),
                proxyThroughNginx = env.lookup("evaka.bucket.proxy_through_nginx") ?: true,
                data = env.lookup("evaka.bucket.data"),
                attachments = env.lookup("evaka.bucket.attachments"),
                decisions = env.lookup("evaka.bucket.decisions"),
                feeDecisions = env.lookup("evaka.bucket.fee_decisions"),
                voucherValueDecisions = env.lookup("evaka.bucket.voucher_value_decisions"),
            )
    }
}

data class KoskiEnv(
    val url: String,
    val sourceSystem: String,
    val user: String,
    val secret: Sensitive<String>,
    val municipalityCallerId: String,
    val syncRangeStart: LocalDate?,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            KoskiEnv(
                url = env.lookup("evaka.integration.koski.url"),
                sourceSystem = env.lookup("evaka.integration.koski.source_system"),
                user = env.lookup("evaka.integration.koski.user"),
                secret = Sensitive(env.lookup("evaka.integration.koski.secret")),
                municipalityCallerId =
                    env.lookup("evaka.integration.koski.municipality_caller_id") ?: "espooevaka",
                syncRangeStart = env.lookup("evaka.integration.koski.sync_range_start"),
            )
    }
}

data class VardaEnv(
    val url: URI,
    val sourceSystem: String,
    val basicAuth: Sensitive<String>,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
    val localDevPort: Int?,
    val ratePerSec: Double?,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            VardaEnv(
                url = env.lookup("evaka.integration.varda.url"),
                sourceSystem = env.lookup("evaka.integration.varda.source_system"),
                basicAuth = Sensitive(env.lookup("evaka.integration.varda.basic_auth") ?: ""),
                startDate = env.lookup("evaka.integration.varda.start_date"),
                endDate = env.lookup("evaka.integration.varda.end_date"),

                // Port that's forwarded to Varda for local development
                localDevPort = env.lookup("evaka.integration.varda.local_dev_port"),

                // Varda has a rate limit of 2 requests per second
                ratePerSec = env.lookup("evaka.integration.varda.rate_per_sec"),
            )
    }
}

data class MutpaEnv(
    val url: String,
    val userId: String,
    val password: Sensitive<String>,
    val xroadClientId: String,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            MutpaEnv(
                url =
                    env.lookup(
                        "evaka.integration.mutpa.url",
                        "evaka.integration.dvv_modifications.url",
                    ),
                userId =
                    env.lookup(
                        "evaka.integration.mutpa.user_id",
                        "evaka.integration.dvv_modifications.user_id",
                    ),
                password =
                    Sensitive(
                        env.lookup(
                            "evaka.integration.mutpa.password",
                            "evaka.integration.dvv_modifications.password",
                        ),
                    ),
                xroadClientId =
                    env.lookup(
                        "evaka.integration.mutpa.xroad_client_id",
                        "evaka.integration.dvv_modifications.xroad_client_id",
                    ),
            )
    }
}

data class VtjEnv(val username: String, val password: Sensitive<String>?) {
    companion object {
        fun fromEnvironment(env: Environment) =
            VtjEnv(
                username = env.lookup("evaka.integration.vtj.username"),
                password = env.lookup<String?>("evaka.integration.vtj.password")?.let(::Sensitive),
            )
    }
}

data class VtjXroadEnv(
    val trustStore: KeystoreEnv?,
    val keyStore: KeystoreEnv?,
    val address: String,
    val httpClientCertificateCheck: Boolean,
    val client: VtjXroadClientEnv,
    val service: VtjXroadServiceEnv,
    val protocolVersion: String,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            VtjXroadEnv(
                trustStore =
                    env.lookup<URI?>("evaka.integration.vtj.xroad.trust_store.location")?.let {
                        location ->
                        KeystoreEnv(
                            location = location,
                            type =
                                env.lookup("evaka.integration.vtj.xroad.trust_store.type")
                                    ?: "pkcs12",
                            password =
                                Sensitive(
                                    env.lookup("evaka.integration.vtj.xroad.trust_store.password")
                                        ?: "",
                                ),
                        )
                    },
                keyStore =
                    env.lookup<URI?>("evaka.integration.vtj.xroad.key_store.location")?.let {
                        location ->
                        KeystoreEnv(
                            location = location,
                            type =
                                env.lookup("evaka.integration.vtj.xroad.key_store.type")
                                    ?: "pkcs12",
                            password =
                                Sensitive(
                                    env.lookup("evaka.integration.vtj.xroad.key_store.password")
                                        ?: "",
                                ),
                        )
                    },
                address = env.lookup("evaka.integration.vtj.xroad.address") ?: "",
                httpClientCertificateCheck =
                    env.lookup("evaka.integration.vtj.xroad.certificate_check") ?: true,
                client = VtjXroadClientEnv.fromEnvironment(env),
                service = VtjXroadServiceEnv.fromEnvironment(env),
                protocolVersion =
                    env.lookup("evaka.integration.vtj.xroad.protocol_version") ?: "4.0",
            )
    }
}

data class VtjXroadClientEnv(
    val instance: String,
    val memberClass: String,
    val memberCode: String,
    val subsystemCode: String,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            VtjXroadClientEnv(
                instance = env.lookup("evaka.integration.vtj.xroad.client.instance") ?: "",
                memberClass = env.lookup("evaka.integration.vtj.xroad.client.member_class") ?: "",
                memberCode = env.lookup("evaka.integration.vtj.xroad.client.member_code") ?: "",
                subsystemCode =
                    env.lookup("evaka.integration.vtj.xroad.client.subsystem_code") ?: "",
            )
    }
}

data class VtjXroadServiceEnv(
    val instance: String,
    val memberClass: String,
    val memberCode: String,
    val subsystemCode: String,
    val serviceCode: String,
    val serviceVersion: String?,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            VtjXroadServiceEnv(
                instance = env.lookup("evaka.integration.vtj.xroad.service.instance") ?: "",
                memberClass = env.lookup("evaka.integration.vtj.xroad.service.member_class") ?: "",
                memberCode = env.lookup("evaka.integration.vtj.xroad.service.member_code") ?: "",
                subsystemCode =
                    env.lookup("evaka.integration.vtj.xroad.service.subsystem_code") ?: "",
                serviceCode = env.lookup("evaka.integration.vtj.xroad.service.service_code") ?: "",
                serviceVersion = env.lookup("evaka.integration.vtj.xroad.service.service_version"),
            )
    }
}

/** Configuration for Suomi.fi Messages API integration */
data class SfiEnv(
    /**
     * Identifier of the service making requests to the Messages API.
     *
     * Given by VIA.
     */
    val serviceIdentifier: String,
    /** Configuration for sending messages on real paper (vs digital messages). */
    val printing: SfiPrintingEnv,
    /**
     * Contact details for a person in the organization making API requests.
     *
     * Not mandatory, but used e.g. to communicate about errors
     */
    val contactPerson: SfiContactPersonEnv,
    /**
     * Contact details for the organization making API requests.
     *
     * Mandatory for paper posting testing
     */
    val contactOrganization: SfiContactOrganizationEnv,
    /** URI of the messages REST API endpoint */
    val restAddress: URI?,
    /** Username for the messages REST API, also known as "systemId" */
    val restUsername: String?,
    /**
     * SSM parameter name for the messages REST API password.
     *
     * The service instance must have the permission to perform the following operations on it:
     * - GetParameter
     * - PutParameter
     * - LabelParameterVersion
     *
     * Required first time manual setup: save the password received from Suomi.fi to SSM and add the
     * label CURRENT to it
     */
    val restPasswordSsmName: String?,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            SfiEnv(
                serviceIdentifier = env.lookup("evaka.integration.sfi.service_identifier"),
                printing = SfiPrintingEnv.fromEnvironment(env),
                contactPerson = SfiContactPersonEnv.fromEnvironment(env),
                contactOrganization = SfiContactOrganizationEnv.fromEnvironment(env),
                restAddress = env.lookup("evaka.integration.sfi.rest_address"),
                restUsername = env.lookup("evaka.integration.sfi.rest_username"),
                restPasswordSsmName = env.lookup("evaka.integration.sfi.rest_password_ssm_name"),
            )
    }
}

data class SfiPrintingEnv(
    /** Billing ID sent to the printing provider */
    val billingId: String,
    /** Billing password, if required by the printing provider */
    val billingPassword: Sensitive<String>?,
    /** Optional costpool identifier sent to the printing provider */
    val costPool: String? = null,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            SfiPrintingEnv(
                billingId = env.lookup("evaka.integration.sfi.printing.billing.id"),
                billingPassword =
                    env.lookup<String?>("evaka.integration.sfi.printing.billing.password")
                        ?.let(::Sensitive),
                costPool = env.lookup("evaka.integration.sfi.printing.billing.costpool"),
            )
    }
}

data class SfiContactPersonEnv(val email: String?) {
    companion object {
        fun fromEnvironment(env: Environment) =
            SfiContactPersonEnv(email = env.lookup("evaka.integration.sfi.contact_person.email"))
    }
}

data class SfiContactOrganizationEnv(
    val name: String?,
    val streetAddress: String?,
    val postalCode: String?,
    val postOffice: String?,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            SfiContactOrganizationEnv(
                name = env.lookup("evaka.integration.sfi.contact_organization.name"),
                streetAddress =
                    env.lookup("evaka.integration.sfi.contact_organization.street_address"),
                postalCode = env.lookup("evaka.integration.sfi.contact_organization.postal_code"),
                postOffice = env.lookup("evaka.integration.sfi.contact_organization.post_office"),
            )
    }
}

data class KeystoreEnv(
    val location: URI,
    val type: String = "pkcs12",
    val password: Sensitive<String>? = null,
) {
    fun load(): KeyStore =
        KeyStore.getInstance(type).apply {
            UrlResource(location).inputStream.use { load(it, password?.value?.toCharArray()) }
        }
}

data class ScheduledJobsEnv<T : Enum<T>>(val jobs: Map<T, ScheduledJobSettings>) {
    companion object {
        fun <T : Enum<T>> fromEnvironment(
            defaults: Map<T, ScheduledJobSettings>,
            prefix: String,
            env: Environment,
        ) =
            ScheduledJobsEnv(
                defaults.mapValues { (job, default) ->
                    val envPrefix = "$prefix.${snakeCaseName(job)}"
                    logger.info { "Creating ScheduledJobSettings for $envPrefix" }
                    ScheduledJobSettings(
                        enabled = env.lookup("$envPrefix.enabled") ?: default.enabled,
                        schedule =
                            env.lookup<String?>("$envPrefix.cron")?.let(JobSchedule::cron)
                                ?: default.schedule,
                        retryCount = env.lookup("$envPrefix.retry_count") ?: default.retryCount,
                    )
                },
            )
    }
}

data class OphEnv(val organizerOid: String, val organizerId: String, val municipalityCode: String) {
    companion object {
        fun fromEnvironment(env: Environment): OphEnv {
            return OphEnv(
                organizerOid = env.lookup("evaka.oph.organizer_oid"),
                municipalityCode = env.lookup("evaka.oph.municipality_code"),
                organizerId = env.lookup("evaka.oph.organizer_id"),
            )
        }
    }
}

data class CitizenCalendarEnv(val calendarOpenBeforePlacementDays: Int) {
    companion object {
        fun fromEnvironment(env: Environment): CitizenCalendarEnv {
            return CitizenCalendarEnv(
                calendarOpenBeforePlacementDays =
                    env.lookup("evaka.citizen.calendar.calendar_open_before_placement_days") ?: 30,
            )
        }
    }
}

data class JamixEnv(val url: URI, val user: String, val password: Sensitive<String>) {
    companion object {
        fun fromEnvironment(env: Environment): JamixEnv {
            return JamixEnv(
                // URL up to the operation name, e.g. https://fi.jamix.cloud/japi/pirnet/
                url = URI.create(env.lookup("evaka.integration.jamix.url")),
                user = env.lookup("evaka.integration.jamix.user"),
                password = Sensitive(env.lookup("evaka.integration.jamix.password")),
            )
        }
    }
}

data class NekkuEnv(
    val url: URI,
    val apikey: Sensitive<String>,
    val orderFreeze: NekkuOrderFreeze? = null,
) {
    companion object {
        fun fromEnvironment(env: Environment): NekkuEnv {
            return NekkuEnv(
                // URL up to the operation name/
                url = URI.create(env.lookup("evaka.integration.nekku.url")),
                apikey = Sensitive(env.lookup("evaka.integration.nekku.apikey")),
                orderFreeze =
                    run {
                        val startsAtKey = "evaka.integration.nekku.order_freeze.starts_at"
                        val deliveryDatesBeforeKey =
                            "evaka.integration.nekku.order_freeze.delivery_dates_before"
                        if (
                            env.lookup<String?>(startsAtKey) == null &&
                                env.lookup<String?>(deliveryDatesBeforeKey) == null
                        )
                            null
                        else
                            NekkuOrderFreeze(
                                startsAt =
                                    HelsinkiDateTime.from(
                                        ZonedDateTime.parse(env.lookup<String>(startsAtKey)),
                                    ),
                                deliveryDatesBefore =
                                    LocalDate.parse(env.lookup<String>(deliveryDatesBeforeKey)),
                            )
                    },
            )
        }
    }
}

/** eNivel is reached either with a client certificate and key, or with a [devSource]. */
data class EnivelEnv(
    val url: URI,
    val clientCertificatePem: String?,
    val clientKeyPem: Sensitive<String>?,
    /** Sent instead of a client certificate to a local eNivel, which trusts it as the source */
    val devSource: String? = null,
) {
    init {
        val certificateMode = clientCertificatePem != null && clientKeyPem != null
        val anyPem = clientCertificatePem != null || clientKeyPem != null
        check(if (devSource == null) certificateMode else !anyPem) {
            "Configure either both evaka.integration.enivel.client_certificate_pem and " +
                "evaka.integration.enivel.client_key_pem, or evaka.integration.enivel.dev_source"
        }
        check(devSource != null || url.scheme == "https") {
            "evaka.integration.enivel.url must be an https address when eNivel is reached with " +
                "a client certificate"
        }
    }

    companion object {
        fun fromEnvironment(env: Environment): EnivelEnv {
            val devSource = env.lookup<String?>("evaka.integration.enivel.dev_source")
            check(devSource == null || env.activeProfiles.contains("local")) {
                "evaka.integration.enivel.dev_source is for a local eNivel only and is refused " +
                    "without the local profile"
            }
            return EnivelEnv(
                url = URI.create(env.lookup("evaka.integration.enivel.url")),
                clientCertificatePem =
                    env.lookup("evaka.integration.enivel.client_certificate_pem"),
                clientKeyPem =
                    env.lookup<String?>("evaka.integration.enivel.client_key_pem")?.let {
                        Sensitive(it)
                    },
                devSource = devSource,
            )
        }
    }
}

data class AromiEnv(
    val sftp: SftpEnv,
    val filePattern: String,
    // window offsets control the extent of the prediction window
    val windowStartOffset: Long,
    val windowEndOffset: Long,
) {
    companion object {
        fun fromEnvironment(env: Environment): AromiEnv {
            return AromiEnv(
                sftp =
                    SftpEnv(
                        host = env.lookup("evaka.integration.aromi.sftp.host"),
                        port = env.lookup("evaka.integration.aromi.sftp.port") ?: 22,
                        hostKeys = env.lookup("evaka.integration.aromi.sftp.host_keys"),
                        username = env.lookup("evaka.integration.aromi.sftp.username"),
                        password =
                            env.lookup<String?>("evaka.integration.aromi.sftp.password")?.let {
                                Sensitive(it)
                            },
                        privateKey =
                            env.lookup<String?>("evaka.integration.aromi.sftp.private_key")?.let {
                                Sensitive(it)
                            },
                    ),
                filePattern = env.lookup("evaka.integration.aromi.file_pattern"),
                windowStartOffset =
                    env.lookup<Long?>("evaka.integration.aromi.window_start_offset") ?: 3L,
                windowEndOffset =
                    env.lookup<Long?>("evaka.integration.aromi.window_end_offset") ?: 21L,
            )
        }
    }
}

data class SftpEnv(
    val host: String,
    val port: Int,
    val hostKeys: List<String>,
    val username: String,
    val password: Sensitive<String>?,
    val privateKey: Sensitive<String>?,
) {
    init {
        check(listOfNotNull(password, privateKey).size == 1) {
            "Either password or private key must be provided"
        }
        check(hostKeys.isNotEmpty()) { "At least one host key must be provided" }
    }
}

data class Sensitive<T>(@JsonValue val value: T) {
    override fun toString(): String = "**REDACTED**"
}

inline fun <reified T> Environment.lookup(key: String, vararg deprecatedKeys: String): T {
    val value = lookup<T>(key, deprecatedKeys, ResolvableType.forType(typeOf<T>().javaType))
    if (value == null && null !is T) {
        error("Missing required configuration: $key (environment variable ${key.toSystemEnvKey()})")
    } else {
        return value as T
    }
}

private val logger = KotlinLogging.logger {}

fun <T> Environment.lookup(
    key: String,
    deprecatedKeys: Array<out String>,
    type: ResolvableType,
): T? {
    val binder = Binder.get(this)
    val bindable = Bindable.of<T & Any>(type)
    for (legacyKey in deprecatedKeys) {
        val result =
            try {
                binder.bind(legacyKey.toBinderKey(), bindable)
            } catch (e: Exception) {
                throw EnvLookupException(legacyKey, e)
            }
        if (result.isBound) {
            logger.warn {
                "Using deprecated configuration key $legacyKey instead of $key (environment variable ${key.toSystemEnvKey()})"
            }
            return result.get()
        }
    }
    val result =
        try {
            binder.bind(key.toBinderKey(), bindable)
        } catch (e: Exception) {
            throw EnvLookupException(key, e)
        }
    return if (result.isBound) result.get() else null
}

class EnvLookupException(key: String, cause: Throwable) :
    RuntimeException(
        "Failed to lookup configuration key $key (environment variable ${key.toSystemEnvKey()})",
        cause,
    )

// Reference: Spring SystemEnvironmentPropertySource
fun String.toSystemEnvKey() = uppercase(Locale.ENGLISH).replace('.', '_').replace('-', '_')

// Reference: Spring ConfigurationPropertyName (only allows kebab-case element names)
private fun String.toBinderKey() = replace('_', '-')

private fun snakeCaseName(job: Enum<*>): String =
    job.name
        .flatMapIndexed { idx, ch ->
            when {
                idx == 0 -> listOf(ch.lowercaseChar())
                ch.isUpperCase() -> listOf('_', ch.lowercaseChar())
                else -> listOf(ch)
            }
        }
        .joinToString(separator = "")

data class ChildDocumentArchivalEnv(val delayDays: Int, val limit: Int) {
    companion object {
        fun fromEnvironment(env: Environment) =
            ChildDocumentArchivalEnv(
                delayDays = env.lookup("evaka.child_document_archival_delay_days") ?: 30,
                limit = env.lookup("evaka.child_document_archival_limit") ?: 0,
            )
    }
}

data class MessageRemovalEnv(
    /** Maximum number of entries to delete *per data type*. */
    val limit: Int,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            MessageRemovalEnv(limit = env.lookup("evaka.message_removal.limit") ?: 0)
    }
}

/** How eVaka uses the basic info query of VTJ-muutosrajapinta instead of SOAP */
enum class VtjMutpaMode {
    OFF,
    /**
     * Queries use SOAP, and their results are compared with the basic info query. A refresh caused
     * by modifications from muutosrajapinta is compared with the result of applying the
     * modifications.
     */
    COMPARE,
}

data class VtjSyncEnv(
    /** Maximum number of persons that the nightly sync job plans a VTJ sync for. */
    val limit: Int,
) {
    companion object {
        fun fromEnvironment(env: Environment) =
            VtjSyncEnv(limit = env.lookup("evaka.vtj_sync.limit") ?: 200)
    }
}

data class DataRetentionEnv(val personsPerNight: Int, val maxDurationPerNight: Duration) {
    companion object {
        fun fromEnvironment(env: Environment) =
            DataRetentionEnv(
                personsPerNight = env.lookup("evaka.data_retention.persons_per_night") ?: 0,
                maxDurationPerNight =
                    Duration.ofMinutes(
                        env.lookup("evaka.data_retention.max_minutes_per_night") ?: 60,
                    ),
            )
    }
}

data class ArchiveEnv(
    /** URL up to the endpoint name e.g. http://10.0.0.10/archive-core/ */
    val url: URI,
    val useMockClient: Boolean,
    val userId: String,
    val userRole: String,
    val metadataMainNamespace: String,
    val metadataPolicyNamespace: String,
    val masterId: String,
    val virtualArchiveId: String,
) {

    companion object {
        fun fromEnvironment(env: Environment) =
            ArchiveEnv(
                url = URI.create(env.lookup("evaka.integration.sarma.url")),
                useMockClient = env.lookup("evaka.integration.sarma.use_mock_client") ?: false,
                userId = env.lookup("evaka.integration.sarma.user_id"),
                userRole = env.lookup("evaka.integration.sarma.user_role"),
                metadataMainNamespace =
                    env.lookup("evaka.integration.sarma.metadata_main_namespace"),
                metadataPolicyNamespace =
                    env.lookup("evaka.integration.sarma.metadata_policy_namespace"),
                masterId = env.lookup("evaka.integration.sarma.master_id"),
                virtualArchiveId = env.lookup("evaka.integration.sarma.virtual_archive_id"),
            )
    }
}

data class ArchivalPoolEnv(val poolThrottleIntervalSeconds: Long, val poolConcurrency: Int) {
    fun toPoolConfig() =
        AsyncJobPool.Config(
            concurrency = this.poolConcurrency,
            throttleInterval = Duration.ofSeconds(this.poolThrottleIntervalSeconds),
        )

    companion object {
        fun fromEnvironment(env: Environment) =
            ArchivalPoolEnv(
                poolThrottleIntervalSeconds =
                    env.lookup<Long?>("evaka.archival_pool_throttle_interval_seconds") ?: 0,
                poolConcurrency = env.lookup<Int?>("evaka.archival_pool_concurrency") ?: 4,
            )
    }
}
