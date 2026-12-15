// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.shared.config

import evaka.core.ArchivalPoolEnv
import evaka.core.EvakaEnv
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import io.opentelemetry.api.trace.Tracer
import java.time.Duration
import org.jdbi.v3.core.Jdbi
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.ApplicationListener
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment

private fun emailThrottleInterval(maxEmailsPerSecondRate: Int) =
    Duration.ofSeconds(1).dividedBy(maxEmailsPerSecondRate.toLong())

@Configuration
class AsyncJobConfig {
    @Bean
    fun asyncJobRunner(jdbi: Jdbi, tracer: Tracer, env: Environment): AsyncJobRunner<AsyncJob> =
        AsyncJobRunner(
            AsyncJob::class,
            listOf(
                AsyncJob.main,
                // this is a reasonable default but should probably be configurable
                AsyncJob.email.withThrottleInterval(
                    emailThrottleInterval(maxEmailsPerSecondRate = 14),
                ),
                AsyncJob.urgent,
                AsyncJob.citizenPush,
                AsyncJob.varda,
                AsyncJob.dataRetention,
                AsyncJob.suomiFi.withThrottleInterval(
                    Duration.ofSeconds(1).takeIf { env.activeProfiles.contains("production") },
                ),
                AsyncJob.nightly,
                AsyncJob.archival.withConfig(ArchivalPoolEnv.fromEnvironment(env).toPoolConfig()),
                AsyncJob.enivel,
            ),
            jdbi,
            tracer,
        )

    @Bean
    fun asyncJobRunnerStarter(
        asyncJobRunners: List<AsyncJobRunner<*>>,
        evakaEnv: EvakaEnv,
        meterRegistry: MeterRegistry,
    ) =
        ApplicationListener<ApplicationReadyEvent> {
            val logger = KotlinLogging.logger {}
            if (evakaEnv.asyncJobRunnerDisabled) {
                logger.info { "Async job runners disabled" }
            } else {
                asyncJobRunners.forEach {
                    it.registerMeters(meterRegistry)
                    it.enableAfterCommitHooks()
                    it.startBackgroundPolling()
                    logger.info { "Async job runner ${it.name} started" }
                }
            }
        }
}
