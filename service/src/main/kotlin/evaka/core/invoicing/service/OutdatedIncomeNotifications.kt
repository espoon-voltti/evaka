// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.invoicing.service

import evaka.core.EmailEnv
import evaka.core.daycare.domain.Language
import evaka.core.emailclient.Email
import evaka.core.emailclient.EmailClient
import evaka.core.emailclient.IEmailMessageProvider
import evaka.core.invoicing.data.insertIncome
import evaka.core.invoicing.domain.IncomeEffect
import evaka.core.invoicing.domain.IncomeRequest
import evaka.core.person.NotificationCategory
import evaka.core.shared.PersonId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.async.AsyncJobType
import evaka.core.shared.async.removeUnclaimedJobs
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.webpush.CitizenPushNotification
import evaka.core.webpush.CitizenPushNotifications
import evaka.core.webpush.hasCitizenPushSubscriptions
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import tools.jackson.databind.json.JsonMapper

private val logger = KotlinLogging.logger {}

@Service
class OutdatedIncomeNotifications(
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val emailClient: EmailClient,
    private val citizenPushNotifications: CitizenPushNotifications,
    private val emailMessageProvider: IEmailMessageProvider,
    private val emailEnv: EmailEnv,
    private val mapper: JsonMapper,
) {
    init {
        asyncJobRunner.registerHandler(::sendEmail)
        asyncJobRunner.registerHandler(::createExpiredIncome)
    }

    fun scheduleNotifications(tx: Database.Transaction, clock: EvakaClock): Int {
        tx.removeUnclaimedJobs(
            setOf(AsyncJobType(AsyncJob.SendOutdatedIncomeNotificationEmail::class)),
        )

        // The 4-week window contains the 2-week window. expiringIncomes skips a guardian who got
        // the same notification type within a month, so after the initial notification the
        // guardian drops out of this list and can get the reminder instead.
        val guardiansForInitialNotification =
            tx.expiringIncomes(
                clock.now().toLocalDate(),
                FiniteDateRange(clock.today(), clock.today().plusWeeks(4)),
                IncomeNotificationType.INITIAL_EMAIL,
            )

        val guardiansForReminderNotification =
            tx.expiringIncomes(
                    clock.now().toLocalDate(),
                    FiniteDateRange(clock.today(), clock.today().plusWeeks(2)),
                    IncomeNotificationType.REMINDER_EMAIL,
                )
                .filter { reminder ->
                    guardiansForInitialNotification.none { it.personId == reminder.personId }
                }

        val guardiansForExpirationNotification =
            tx.expiringIncomes(
                    clock.now().toLocalDate(),
                    FiniteDateRange(clock.today().minusDays(1), clock.today().minusDays(1)),
                    IncomeNotificationType.EXPIRED_EMAIL,
                )
                .filter { expired ->
                    guardiansForInitialNotification.none { it.personId == expired.personId } &&
                        guardiansForReminderNotification.none { it.personId == expired.personId }
                }

        asyncJobRunner.plan(
            tx,
            payloads =
                guardiansForInitialNotification
                    .map {
                        AsyncJob.SendOutdatedIncomeNotificationEmail(
                            it.personId,
                            IncomeNotificationType.INITIAL_EMAIL,
                            it.expirationDate,
                        )
                    }
                    .plus(
                        guardiansForReminderNotification.map {
                            AsyncJob.SendOutdatedIncomeNotificationEmail(
                                it.personId,
                                IncomeNotificationType.REMINDER_EMAIL,
                                it.expirationDate,
                            )
                        },
                    )
                    .plus(
                        guardiansForExpirationNotification.map {
                            AsyncJob.SendOutdatedIncomeNotificationEmail(
                                it.personId,
                                IncomeNotificationType.EXPIRED_EMAIL,
                                it.expirationDate,
                            )
                        },
                    )
                    .plus(
                        guardiansForExpirationNotification.map {
                            AsyncJob.CreateExpiredIncome(it.personId, it.expirationDate)
                        },
                    ),
            runAt = clock.now(),
        )

        logger.info {
            "OutdatedIncomeNotification scheduled notification emails: ${guardiansForInitialNotification.size} initial, ${guardiansForReminderNotification.size} reminders and ${guardiansForExpirationNotification.size} expired"
        }

        return guardiansForInitialNotification.size +
            guardiansForReminderNotification.size +
            guardiansForExpirationNotification.size
    }

    fun sendEmail(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.SendOutdatedIncomeNotificationEmail,
    ) {
        val recipient =
            db.read { tx -> tx.getIncomeNotificationRecipient(msg.guardianId) } ?: return
        val hasPush = db.read { tx -> tx.hasCitizenPushSubscriptions(msg.guardianId) }
        if (!recipient.hasEmail && !hasPush) return

        logger.info {
            "OutdatedIncomeNotifications: sending ${msg.type} notification to ${msg.guardianId}"
        }

        if (recipient.hasEmail) {
            Email.create(
                    dbc = db,
                    category = NotificationCategory.INCOME_NOTIFICATION,
                    personId = msg.guardianId,
                    fromAddress = emailEnv.sender(recipient.language),
                    content = emailMessageProvider.incomeNotification(msg.type, recipient.language),
                    traceId = msg.guardianId.toString(),
                )
                ?.also { emailClient.send(it) }
        }
        db.transaction { tx ->
            citizenPushNotifications.plan(
                tx,
                clock.now(),
                msg.guardianId,
                CitizenPushNotification.Income(
                    msg.type,
                    expirationDate = msg.incomeExpirationDate,
                    deadline = null,
                ),
            )
            tx.createIncomeNotification(msg.guardianId, msg.type)
        }
    }

    fun createExpiredIncome(
        db: Database.Connection,
        clock: EvakaClock,
        msg: AsyncJob.CreateExpiredIncome,
    ) {
        db.transaction {
            val dayAfterExpiration = msg.incomeExpirationDate.plusDays(1)
            if (!it.personHasActiveIncomeOnDate(msg.guardianId, dayAfterExpiration)) {
                it.insertIncome(
                    now = clock.now(),
                    income =
                        IncomeRequest(
                            personId = msg.guardianId,
                            effect = IncomeEffect.INCOMPLETE,
                            validFrom = dayAfterExpiration,
                            validTo = null,
                            data = emptyMap(),
                            notes = "Created automatically because previous income expired",
                        ),
                    createdBy = AuthenticatedUser.SystemInternalUser.evakaUserId,
                )

                asyncJobRunner.plan(
                    it,
                    listOf(
                        AsyncJob.GenerateFinanceDecisions.forAdult(
                            msg.guardianId,
                            DateRange(dayAfterExpiration, null),
                        ),
                    ),
                    runAt = clock.now(),
                )
            }
        }
    }
}

internal data class IncomeNotificationRecipient(val language: Language, val hasEmail: Boolean)

/** Null when the person does not exist */
internal fun Database.Read.getIncomeNotificationRecipient(
    id: PersonId,
): IncomeNotificationRecipient? = createQuery {
    sql("SELECT language, email IS NOT NULL AS has_email FROM person WHERE id = ${bind(id)}")
}
    .exactlyOneOrNull {
        IncomeNotificationRecipient(
            language =
                column<String?>("language")?.lowercase()?.let(Language::tryValueOf) ?: Language.fi,
            hasEmail = column("has_email"),
        )
    }
