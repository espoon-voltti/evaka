// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.shared.job

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.AuditId
import evaka.core.ChildDocumentArchivalEnv
import evaka.core.DataRetentionEnv
import evaka.core.EvakaEnv
import evaka.core.ScheduledJobsEnv
import evaka.core.VtjSyncEnv
import evaka.core.application.PendingDecisionNotificationService
import evaka.core.application.cancelOutdatedSentTransferApplications
import evaka.core.application.removeOldDrafts
import evaka.core.aromi.AromiService
import evaka.core.assistance.endAssistanceFactorsWhichBelongToPastPlacements
import evaka.core.assistanceneed.vouchercoefficient.endOutdatedAssistanceNeedVoucherCoefficients
import evaka.core.attachment.AttachmentService
import evaka.core.attendance.addMissingStaffAttendanceDepartures
import evaka.core.calendarevent.CalendarEventNotificationService
import evaka.core.caseprocess.migrateProcessMetadata
import evaka.core.dailyservicetimes.deleteOldDailyServiceTimeNotifications
import evaka.core.dataremoval.MessageRemovalService
import evaka.core.dataremoval.deleteOrAnonymiseEvakaUsersOfDeletedPersons
import evaka.core.dataremoval.planDataRetentionRuns
import evaka.core.daycare.controllers.removeDaycareAclForRole
import evaka.core.daycare.planPersonalMobileDeviceCleanup
import evaka.core.document.archival.planChildDocumentArchival
import evaka.core.document.childdocument.ChildDocumentService
import evaka.core.document.childdocument.endExpiredChildDocumentDecisions
import evaka.core.employee.deactivateInactiveEmployees
import evaka.core.employee.deleteNeverLoggedInSsnEmployees
import evaka.core.invoicing.service.FinanceDecisionGenerator
import evaka.core.invoicing.service.InvoiceGenerator
import evaka.core.invoicing.service.NewCustomerIncomeNotification
import evaka.core.invoicing.service.OutdatedIncomeNotifications
import evaka.core.jamix.JamixService
import evaka.core.koski.KoskiUpdateService
import evaka.core.messaging.upsertEmployeeMessageAccount
import evaka.core.nekku.NekkuService
import evaka.core.nekku.planNekku4daySpecifyOrderJobs
import evaka.core.nekku.planNekkuDayBeforeOrderJobs
import evaka.core.nekku.planNekkuWeeklyOrderJobs
import evaka.core.note.child.daily.deleteExpiredNotes
import evaka.core.person.cleanUpInactivePeople
import evaka.core.person.deleteExpiredEmailVerifications
import evaka.core.reports.freezeVoucherValueReportRows
import evaka.core.reservations.MissingHolidayReservationsReminders
import evaka.core.reservations.MissingReservationsReminders
import evaka.core.reservations.deleteInvalidatedShiftCareReservationsAfterDate
import evaka.core.sficlient.SfiAsyncJobs
import evaka.core.sficlient.SfiMessagesClient
import evaka.core.shared.ChildId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.async.removeOldAsyncJobs
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.auth.PasswordBlacklist
import evaka.core.shared.auth.getEndedDaycareAclRows
import evaka.core.shared.auth.upsertAclRowsFromScheduled
import evaka.core.shared.db.Database
import evaka.core.shared.db.runSanityChecks
import evaka.core.shared.domain.EvakaClock
import evaka.core.titania.cleanTitaniaErrors
import evaka.core.varda.VardaUpdateService
import evaka.core.varda.freezeVardaSync
import evaka.core.vtj.VtjSyncService
import evaka.core.vtj.mutpa.MutpaModificationsBatchRefreshService
import evaka.core.vtj.updateMailingAddressesFromPeriods
import io.github.oshai.kotlinlogging.KotlinLogging
import io.opentelemetry.api.trace.Tracer
import java.nio.file.Path
import java.time.LocalTime
import org.springframework.stereotype.Component

enum class ScheduledJob(
    val fn: (ScheduledJobs, Database.Connection, EvakaClock) -> Unit,
    val defaultSettings: ScheduledJobSettings,
) {
    CancelOutdatedTransferApplications(
        ScheduledJobs::cancelOutdatedTransferApplications,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly()),
    ),
    CompleteChildDocumentsWithExpiredTemplate(
        ScheduledJobs::completeChildDocumentsWithExpiredTemplate,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    // DvvUpdate is the earlier name of MutpaUpdate. Municipalities still enable it with
    // EVAKA_JOB_DVV_UPDATE_*. Enable only one of the two, because both start the same batch.
    DvvUpdate(
        ScheduledJobs::mutpaUpdate,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly()),
    ),
    MutpaUpdate(
        ScheduledJobs::mutpaUpdate,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly()),
    ),
    SyncMissingVtjRelations(
        ScheduledJobs::syncMissingVtjRelations,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    UpdateMailingAddresses(
        ScheduledJobs::updateMailingAddresses,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    EndAssistanceFactorsWhichBelongToPastPlacements(
        ScheduledJobs::endAssistanceFactorsWhichBelongToPastPlacements,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly()),
    ),
    EndOutdatedAssistanceNeedVoucherValueCoefficients(
        ScheduledJobs::endOutdatedAssistanceNeedVoucherValueCoefficients,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    EndExpiredChildDocumentDecisions(
        ScheduledJobs::endExpiredChildDocumentDecisions,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    EndOfDayAttendanceUpkeep(
        ScheduledJobs::endOfDayAttendanceUpkeep,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.daily(LocalTime.of(0, 0))),
    ),
    EndOfDayStaffAttendanceUpkeep(
        ScheduledJobs::endOfDayStaffAttendanceUpkeep,
        ScheduledJobSettings(
            enabled = true,
            schedule = JobSchedule.cron("0 55 * * * *"),
        ), // every hour at minute 55
    ),
    EndOfDayReservationUpkeep(
        ScheduledJobs::endOfDayReservationUpkeep,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    FreezeVoucherValueReports(
        ScheduledJobs::freezeVoucherValueReports,
        ScheduledJobSettings(
            enabled = true,
            schedule = JobSchedule.cron("0 0 0 25 * ?"), // Monthly on 25th
        ),
    ),
    GenerateFinanceDecisions(
        ScheduledJobs::generateFinanceDecisions,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    KoskiUpdate(
        ScheduledJobs::koskiUpdate,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly(), retryCount = 1),
    ),
    RemoveOldAsyncJobs(
        ScheduledJobs::removeOldAsyncJobs,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    RemoveOldDaycareDailyNotes(
        ScheduledJobs::removeExpiredNotes,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.daily(LocalTime.of(6, 30))),
    ),
    RemoveOldDraftApplications(
        ScheduledJobs::removeOldDraftApplications,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly()),
    ),
    SendJamixOrders(
        ScheduledJobs::sendJamixOrders,
        ScheduledJobSettings(
            enabled = false,
            schedule = JobSchedule.cron("0 25 2 * * 2"), // tue @ 2:25
        ),
    ),
    SyncJamixDiets(
        ScheduledJobs::syncJamixDiets,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.cron("0 */10 7-17 * * *")),
    ),
    SyncNekkuCustomers(
        ScheduledJobs::syncNekkuCustomers,
        ScheduledJobSettings(
            enabled = false,
            schedule = JobSchedule.cron("0 */10 7-17 * * *"),
            retryCount = 1,
        ),
    ),
    SyncNekkuSpecialDiets(
        ScheduledJobs::syncNekkuSpecialDiets,
        ScheduledJobSettings(
            enabled = false,
            schedule = JobSchedule.cron("0 */10 7-17 * * *"),
            retryCount = 1,
        ),
    ),
    SyncNekkuProducts(
        ScheduledJobs::syncNekkuProducts,
        // change to better schedule
        ScheduledJobSettings(
            enabled = false,
            schedule = JobSchedule.cron("0 */10 7-17 * * *"),
            retryCount = 1,
        ),
    ),
    SendNekkuOrders(
        ScheduledJobs::sendNekkuWeeklyOrders,
        ScheduledJobSettings(
            enabled = false,
            schedule = JobSchedule.cron("0 0 3 * * 5"), // fri @ 3:00
        ),
    ),
    SendNekkuSpecifyOrders(
        ScheduledJobs::sendNekku4daySpecifyOrders,
        ScheduledJobSettings(
            enabled = false,
            schedule = JobSchedule.cron("0 0 5 * * *"), // daily 5:00 am
        ),
    ),
    SendNekkuDailyOrders(
        ScheduledJobs::sendNekkuDayBeforeOrders,
        ScheduledJobSettings(
            enabled = false,
            schedule = JobSchedule.cron("0 30 9 * * *"), // daily 9:30 am
        ),
    ),
    CleanNekkuOrdersReport(
        ScheduledJobs::cleanNekkuOrdersReport,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.cron("0 0 1 * * *")),
    ),
    SendAromiOrders(
        ScheduledJobs::sendAromiOrders,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly()),
    ),
    SendPendingDecisionReminderEmails(
        ScheduledJobs::sendPendingDecisionReminderEmails,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly()),
    ),
    VardaUpdate(
        ScheduledJobs::vardaUpdate,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly(), retryCount = 1),
    ),
    RemoveGuardiansFromAdults(
        ScheduledJobs::removeGuardiansFromAdults,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly(), retryCount = 1),
    ),
    InactivePeopleCleanup(
        ScheduledJobs::inactivePeopleCleanup,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly(), retryCount = 1),
    ),
    InactiveEmployeesRoleReset(
        ScheduledJobs::inactiveEmployeesRoleReset,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    DeleteNeverLoggedInSsnEmployees(
        ScheduledJobs::deleteNeverLoggedInSsnEmployees,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    SendMissingReservationReminders(
        ScheduledJobs::sendMissingReservationReminders,
        ScheduledJobSettings(
            enabled = false,
            schedule = JobSchedule.cron("0 0 18 * * 0"), // Sunday 18:00
        ),
    ),
    SendMissingHolidayReservationReminders(
        ScheduledJobs::sendMissingHolidayReservationReminders,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.daily(LocalTime.of(17, 0))),
    ),
    SendOutdatedIncomeNotifications(
        ScheduledJobs::sendOutdatedIncomeNotifications,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.daily(LocalTime.of(6, 45))),
    ),
    SendNewCustomerIncomeNotification(
        ScheduledJobs::sendNewCustomerIncomeNotifications,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.daily(LocalTime.of(6, 45))),
    ),
    SendCalendarEventDigests(
        ScheduledJobs::sendCalendarEventDigests,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.daily(LocalTime.of(18, 0))),
    ),
    ScheduleDiscussionTimeReservationReminders(
        ScheduledJobs::scheduleDiscussionTimeReservationReminders,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.daily(LocalTime.of(19, 0))),
    ),
    ScheduleOrphanAttachmentDeletion(
        ScheduledJobs::scheduleOrphanAttachmentDeletion,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    ScheduleMigrateBulletinMessageThreads(
        ScheduledJobs::scheduleMigrateBulletinMessageThreads,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.daily(LocalTime.of(22, 0))),
    ),
    DatabaseSanityChecks(
        ScheduledJobs::databaseSanityChecks,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    /**
     * Rotates the SFI messages REST password.
     *
     * If the SFI messages feature is disabled, this job can be safely enabled but does nothing
     */
    RotateSfiMessagesPassword(
        ScheduledJobs::rotateSfiMessagesPassword,
        ScheduledJobSettings(
            enabled = true,
            schedule = JobSchedule.cron("0 0 0 1 * *"), // first day of the month
        ),
    ),
    GetSfiEvents(
        ScheduledJobs::getSfiEvents,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    CleanTitaniaErrors(
        ScheduledJobs::cleanTitaniaErrors,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    GenerateReplacementInvoices(
        ScheduledJobs::generateReplacementDraftInvoices,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    ImportPasswordBlacklists(
        ScheduledJobs::importPasswordBlacklists,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    DeleteEndedAcl(
        ScheduledJobs::syncAclRows,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    MigrateMetadata(
        ScheduledJobs::migrateMetadata,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),

    /**
     * Removes future non-operation day reservations from children placed in shift care units but
     * without shift care right
     */
    RemoveInvalidatedShiftCareReservations(
        ScheduledJobs::removeInvalidatedShiftCareReservations,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    ArchiveEligibleChildDocuments(
        ScheduledJobs::archiveEligibleChildDocuments,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly()),
    ),
    PlanMessageRemoval(
        ScheduledJobs::planMessageRemoval,
        ScheduledJobSettings(enabled = false, schedule = JobSchedule.nightly()),
    ),
    PlanDataRetention(
        ScheduledJobs::planDataRetention,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.daily(LocalTime.of(2, 0))),
    ),
    CleanUpEvakaUsersOfDeletedPersons(
        ScheduledJobs::cleanUpEvakaUsersOfDeletedPersons,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    DeleteExpiredEmailVerifications(
        ScheduledJobs::deleteExpiredEmailVerifications,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
    DeleteOldDailyServiceTimeNotifications(
        ScheduledJobs::deleteOldDailyServiceTimeNotifications,
        ScheduledJobSettings(enabled = true, schedule = JobSchedule.nightly()),
    ),
}

private val logger = KotlinLogging.logger {}

@Component
class ScheduledJobs(
    private val vardaUpdateService: VardaUpdateService,
    private val evakaEnv: EvakaEnv,
    private val featureConfig: FeatureConfig,
    private val mutpaModificationsBatchRefreshService: MutpaModificationsBatchRefreshService,
    private val pendingDecisionNotificationService: PendingDecisionNotificationService,
    private val invoiceGenerator: InvoiceGenerator,
    private val koskiUpdateService: KoskiUpdateService,
    private val missingReservationsReminders: MissingReservationsReminders,
    private val missingHolidayReservationsReminders: MissingHolidayReservationsReminders,
    private val outdatedIncomeNotifications: OutdatedIncomeNotifications,
    private val newCustomerIncomeNotification: NewCustomerIncomeNotification,
    private val calendarEventNotificationService: CalendarEventNotificationService,
    private val financeDecisionGenerator: FinanceDecisionGenerator,
    private val childDocumentService: ChildDocumentService,
    private val attachmentService: AttachmentService,
    private val jamixService: JamixService,
    private val nekkuService: NekkuService,
    private val aromiService: AromiService,
    private val sfiMessagesClient: SfiMessagesClient?,
    private val sfiAsyncJobs: SfiAsyncJobs,
    private val passwordBlacklist: PasswordBlacklist,
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    private val tracer: Tracer,
    private val childDocumentArchivalEnv: ChildDocumentArchivalEnv,
    private val messageRemovalService: MessageRemovalService,
    private val vtjSyncService: VtjSyncService,
    private val vtjSyncEnv: VtjSyncEnv,
    private val dataRetentionEnv: DataRetentionEnv,
    env: ScheduledJobsEnv<ScheduledJob>,
) : JobSchedule {
    override val jobs: List<ScheduledJobDefinition> =
        env.jobs.map {
            ScheduledJobDefinition(it.key, it.value) { db, clock -> it.key.fn(this, db, clock) }
        }

    fun endAssistanceFactorsWhichBelongToPastPlacements(
        db: Database.Connection,
        clock: EvakaClock,
    ) {
        db.transaction { tx -> tx.endAssistanceFactorsWhichBelongToPastPlacements(clock.today()) }
    }

    fun updateMailingAddresses(db: Database.Connection, clock: EvakaClock) {
        val updated = db.transaction { tx -> tx.updateMailingAddressesFromPeriods(clock.today()) }
        logger.info { "Updated the mailing address of $updated persons" }
    }

    fun endOutdatedAssistanceNeedVoucherValueCoefficients(
        db: Database.Connection,
        clock: EvakaClock,
    ) {
        db.transaction { tx ->
            tx.endOutdatedAssistanceNeedVoucherCoefficients(
                user = AuthenticatedUser.SystemInternalUser,
                now = clock.now(),
            )
        }
    }

    fun endExpiredChildDocumentDecisions(db: Database.Connection, clock: EvakaClock) {
        val today = clock.today()
        val yesterday = today.minusDays(1)
        db.transaction { tx -> tx.endExpiredChildDocumentDecisions(today) }
            .forEach { id ->
                logger.info {
                    "Automatically set an end date of $yesterday to child document decision $id"
                }
            }
    }

    fun endOfDayAttendanceUpkeep(db: Database.Connection, clock: EvakaClock) {
        val today = clock.today()
        db.transaction {
            it.createUpdate {
                    sql(
                        """
WITH attendances_to_end AS (
    SELECT ca.id
    FROM child_attendance ca
    JOIN daycare u ON u.id = ca.unit_id
    LEFT JOIN placement p ON p.child_id = ca.child_id AND daterange(p.start_date, p.end_date, '[]') @> ${bind(today)}
    LEFT JOIN service_need sn ON sn.placement_id = p.id AND daterange(sn.start_date, sn.end_date, '[]') @> ${bind(today)}
    LEFT JOIN backup_care bc ON ca.child_id = bc.child_id AND daterange(bc.start_date, bc.end_date, '[]') @> ${bind(today)}
    WHERE ca.end_time IS NULL AND (
        -- Unit is not open through midnight (checking until midnight but in practice no unit closes at midnight)
        u.shift_care_operation_times[extract(isodow FROM ca.date)].end IS DISTINCT FROM '23:59'::time OR
        -- Child does not have shift care in service need
        coalesce(sn.shift_care = 'NONE', FALSE) OR
        -- No (backup) placement to this unit anymore, as of today
        (p.unit_id IS DISTINCT FROM u.id AND bc.unit_id IS DISTINCT FROM u.id)
    )
)
UPDATE child_attendance
SET end_time = '23:59'::time,
    departed_added_at = ${bind(clock.now())},
    departed_added_by = ${bind(AuthenticatedUser.SystemInternalUser.evakaUserId)},
    departed_modified_at = ${bind(clock.now())},
    departed_modified_by = ${bind(AuthenticatedUser.SystemInternalUser.evakaUserId)}
WHERE id IN (SELECT id FROM attendances_to_end)
""",
                    )
                }
                .execute()
        }
    }

    fun endOfDayStaffAttendanceUpkeep(db: Database.Connection, clock: EvakaClock) {
        db.transaction {
            it.addMissingStaffAttendanceDepartures(
                clock.now(),
                AuthenticatedUser.SystemInternalUser.evakaUserId,
            )
        }
    }

    fun endOfDayReservationUpkeep(db: Database.Connection, clock: EvakaClock) {
        db.transaction {
            it.createUpdate {
                    sql(
                        """
                        DELETE FROM attendance_reservation ar
                        WHERE NOT EXISTS (
                            SELECT 1 FROM placement p
                            WHERE p.child_id = ar.child_id
                            AND ar.date BETWEEN p.start_date AND p.end_date
                        )
                        """,
                    )
                }
                .execute()
        }
    }

    fun mutpaUpdate(db: Database.Connection, clock: EvakaClock) {
        mutpaModificationsBatchRefreshService.scheduleBatch(db, clock)
    }

    fun syncMissingVtjRelations(db: Database.Connection, clock: EvakaClock) {
        vtjSyncService.planMissingSyncs(db, clock, vtjSyncEnv.limit)
    }

    fun koskiUpdate(db: Database.Connection, clock: EvakaClock) {
        koskiUpdateService.scheduleKoskiUploads(db, clock)
    }

    fun vardaUpdate(db: Database.Connection, clock: EvakaClock) {
        vardaUpdateService.updateUnits(db, clock)
        vardaUpdateService.planChildrenUpdate(db, clock)
    }

    fun removeOldDraftApplications(db: Database.Connection, clock: EvakaClock) {
        db.transaction { it.removeOldDrafts(clock) }
    }

    fun cancelOutdatedTransferApplications(db: Database.Connection, clock: EvakaClock) {
        val canceledApplications = db.transaction {
            val applicationIds =
                it.cancelOutdatedSentTransferApplications(
                    clock,
                    AuthenticatedUser.SystemInternalUser.evakaUserId,
                )
            applicationIds
        }
        logger.info {
            "Canceled ${canceledApplications.size} outdated transfer applications (ids: ${canceledApplications.joinToString(", ")})"
        }
    }

    fun sendJamixOrders(db: Database.Connection, clock: EvakaClock) {
        jamixService.planOrders(db, clock)
    }

    fun syncJamixDiets(db: Database.Connection, clock: EvakaClock) {
        jamixService.planDietSync(db, clock)
    }

    fun syncNekkuCustomers(db: Database.Connection, clock: EvakaClock) {
        nekkuService.planNekkuCustomersSync(db, clock)
    }

    fun syncNekkuProducts(db: Database.Connection, clock: EvakaClock) {
        nekkuService.planNekkuProductsSync(db, clock)
    }

    fun sendNekkuWeeklyOrders(db: Database.Connection, clock: EvakaClock) {
        planNekkuWeeklyOrderJobs(db, asyncJobRunner, clock.now())
    }

    fun sendNekku4daySpecifyOrders(db: Database.Connection, clock: EvakaClock) {
        planNekku4daySpecifyOrderJobs(db, asyncJobRunner, clock.now())
    }

    fun sendNekkuDayBeforeOrders(db: Database.Connection, clock: EvakaClock) {
        planNekkuDayBeforeOrderJobs(db, asyncJobRunner, clock.now())
    }

    fun cleanNekkuOrdersReport(db: Database.Connection, clock: EvakaClock) {
        nekkuService.planCleanNekkuOrdersReport(db, clock)
    }

    fun sendAromiOrders(db: Database.Connection, clock: EvakaClock) {
        aromiService.sendOrders(db, clock)
    }

    fun syncNekkuSpecialDiets(db: Database.Connection, clock: EvakaClock) {
        nekkuService.planNekkuSpecialDietsSync(db, clock)
    }

    fun sendPendingDecisionReminderEmails(db: Database.Connection, clock: EvakaClock) {
        pendingDecisionNotificationService.schedulePendingDecisionNotifications(db, clock)
    }

    fun freezeVoucherValueReports(db: Database.Connection, clock: EvakaClock) {
        val now = clock.now()
        db.transaction { freezeVoucherValueReportRows(it, now.year, now.month.value, now) }
    }

    fun generateFinanceDecisions(db: Database.Connection, clock: EvakaClock) {
        db.transaction { financeDecisionGenerator.scheduleBatchGeneration(it) }
    }

    fun removeExpiredNotes(db: Database.Connection, clock: EvakaClock) {
        db.transaction { it.deleteExpiredNotes(clock.now()) }
    }

    fun deleteExpiredEmailVerifications(db: Database.Connection, clock: EvakaClock) {
        db.transaction { tx ->
            val count = tx.deleteExpiredEmailVerifications(clock.now())
            logger.info { "Deleted $count expired email verifications" }
        }
    }

    fun deleteOldDailyServiceTimeNotifications(db: Database.Connection, clock: EvakaClock) {
        db.transaction { tx ->
            val count = tx.deleteOldDailyServiceTimeNotifications(clock.now())
            logger.info { "Deleted $count old daily service time notifications" }
        }
    }

    fun removeOldAsyncJobs(db: Database.Connection, clock: EvakaClock) {
        db.removeOldAsyncJobs(clock.now())
    }

    fun removeGuardiansFromAdults(db: Database.Connection, clock: EvakaClock) {
        val frozen = db.transaction { tx ->
            val childIds =
                tx.createUpdate {
                        sql(
                            """
                DELETE FROM guardian g
                WHERE EXISTS(
                    SELECT FROM person ch 
                    WHERE g.child_id = ch.id AND ch.date_of_birth <= ${bind(clock.today().minusYears(18))}
                )
                RETURNING g.child_id
            """,
                        )
                    }
                    .executeAndReturnGeneratedKeys()
                    .toList<ChildId>()
            tx.freezeVardaSync(childIds, clock.now())
        }
        frozen.forEach { childId ->
            Audit.DataRemovalVardaSyncFrozen.log(targetId = AuditId(childId))
        }
    }

    fun inactivePeopleCleanup(db: Database.Connection, clock: EvakaClock) {
        db.transaction { cleanUpInactivePeople(it, clock.today()) }
    }

    fun inactiveEmployeesRoleReset(db: Database.Connection, clock: EvakaClock) {
        val ids = db.transaction { it.deactivateInactiveEmployees(clock.now()) }
        logger.info { "Roles cleared for ${ids.size} inactive employees: $ids" }
        ids.forEach { Audit.EmployeeDeactivate.log(targetId = AuditId(it)) }
    }

    fun deleteNeverLoggedInSsnEmployees(db: Database.Connection, clock: EvakaClock) {
        val ids = db.transaction { it.deleteNeverLoggedInSsnEmployees(clock.now()) }
        logger.info { "Deleted ${ids.size} SSN employees who never logged in: $ids" }
        ids.forEach { Audit.EmployeeDelete.log(targetId = AuditId(it)) }
    }

    fun sendMissingReservationReminders(db: Database.Connection, clock: EvakaClock) {
        db.transaction { tx ->
            val count = missingReservationsReminders.scheduleReminders(tx, clock)
            logger.info { "Scheduled $count reminders about missing reservations" }
        }
    }

    fun sendMissingHolidayReservationReminders(db: Database.Connection, clock: EvakaClock) {
        db.transaction { tx ->
            val count = missingHolidayReservationsReminders.scheduleReminders(tx, clock)
            logger.info { "Scheduled $count reminders about missing holiday reservations" }
        }
    }

    fun sendOutdatedIncomeNotifications(db: Database.Connection, clock: EvakaClock) {
        db.transaction { tx ->
            val count = outdatedIncomeNotifications.scheduleNotifications(tx, clock)
            logger.info { "Scheduled $count notifications about outdated income" }
        }
    }

    fun sendNewCustomerIncomeNotifications(db: Database.Connection, clock: EvakaClock) {
        db.transaction { tx ->
            val count = newCustomerIncomeNotification.scheduleNotifications(tx, clock)
            logger.info { "Scheduled $count notifications for new customer about income" }
        }
    }

    fun completeChildDocumentsWithExpiredTemplate(db: Database.Connection, clock: EvakaClock) {
        db.transaction { tx ->
            childDocumentService.completeAndPublishChildDocumentsAtEndOfTerm(tx, clock.now())
        }
    }

    fun sendCalendarEventDigests(db: Database.Connection, clock: EvakaClock) {
        calendarEventNotificationService.scheduleCalendarEventDigestEmails(db, clock.now())
    }

    fun scheduleDiscussionTimeReservationReminders(db: Database.Connection, clock: EvakaClock) {
        calendarEventNotificationService.scheduleDiscussionTimeReminders(db, clock.now())
    }

    fun scheduleOrphanAttachmentDeletion(db: Database.Connection, clock: EvakaClock) =
        db.transaction {
            attachmentService.scheduleOrphanAttachmentDeletion(it, clock)
        }

    fun scheduleMigrateBulletinMessageThreads(db: Database.Connection, clock: EvakaClock) =
        db.transaction { tx ->
            asyncJobRunner.plan(
                tx,
                listOf(AsyncJob.MigrateMunicipalMessageThreads(batchSize = 1000)),
                retryCount = 1,
                runAt = clock.now(),
            )
        }

    fun databaseSanityChecks(db: Database.Connection, clock: EvakaClock) = db.transaction {
        runSanityChecks(it, clock)
    }

    fun rotateSfiMessagesPassword(db: Database.Connection, clock: EvakaClock) =
        sfiMessagesClient?.rotatePassword()

    fun cleanTitaniaErrors(db: Database.Connection, clock: EvakaClock) = db.transaction {
        it.cleanTitaniaErrors(clock.now())
    }

    fun generateReplacementDraftInvoices(db: Database.Connection, clock: EvakaClock) =
        invoiceGenerator.generateAllReplacementDraftInvoices(db, clock.today())

    fun importPasswordBlacklists(db: Database.Connection, clock: EvakaClock) =
        evakaEnv.passwordBlacklistDirectory?.let { directory ->
            passwordBlacklist.importBlacklists(db, Path.of(directory))
        }

    fun syncAclRows(db: Database.Connection, clock: EvakaClock) {
        val now = clock.now()
        val today = now.toLocalDate()

        val (endedRows, activatedRows) =
            db.transaction { tx ->
                val ended = tx.getEndedDaycareAclRows(today)
                ended.forEach {
                    removeDaycareAclForRole(
                        tx,
                        asyncJobRunner,
                        now,
                        it.daycareId,
                        it.employeeId,
                        it.role,
                    )
                }

                val activated = tx.upsertAclRowsFromScheduled(today)
                activated
                    .map { it.employeeId }
                    .distinct()
                    .forEach {
                        tx.upsertEmployeeMessageAccount(it)
                        planPersonalMobileDeviceCleanup(tx, asyncJobRunner, now, it)
                    }
                ended to activated
            }

        endedRows.forEach { row ->
            AuditContext()
                .add(row.employeeId)
                .add(row.daycareId)
                .addMeta("role", row.role)
                .addMeta("endDate", row.endDate)
                .observeDate(row.endDate)
                .log(Audit.UnitAclDeleteExpired, clock)
        }
        activatedRows.forEach { row ->
            AuditContext()
                .add(row.employeeId)
                .add(row.daycareId)
                .addMeta("role", row.role)
                .addMeta("startDate", row.startDate)
                .addMeta("endDate", row.endDate)
                .observeDate(row.startDate)
                .log(Audit.UnitAclActivateScheduled, clock)
        }
        logger.info {
            "Removed ${endedRows.size} ended acl row(s), activated ${activatedRows.size} scheduled acl row(s)"
        }
    }

    fun getSfiEvents(db: Database.Connection, clock: EvakaClock) {
        sfiAsyncJobs.getEvents(db, clock)
    }

    fun migrateMetadata(db: Database.Connection, clock: EvakaClock) {
        migrateProcessMetadata(db, clock, featureConfig, tracer)
    }

    fun removeInvalidatedShiftCareReservations(db: Database.Connection, clock: EvakaClock) {
        db.transaction {
            val removalCount = it.deleteInvalidatedShiftCareReservationsAfterDate(clock.today())
            logger.info { "Removed $removalCount invalidated shift care reservations." }
        }
    }

    fun archiveEligibleChildDocuments(db: Database.Connection, clock: EvakaClock) {
        planChildDocumentArchival(
            db,
            clock,
            asyncJobRunner,
            childDocumentArchivalEnv.delayDays,
            childDocumentArchivalEnv.limit,
        )
    }

    fun planMessageRemoval(db: Database.Connection, clock: EvakaClock) =
        messageRemovalService.planMessageRemoval(db, clock)

    fun planDataRetention(db: Database.Connection, clock: EvakaClock) =
        planDataRetentionRuns(
            db,
            clock,
            asyncJobRunner,
            personCount = dataRetentionEnv.personsPerNight,
            maxDuration = dataRetentionEnv.maxDurationPerNight,
            dryRun = dataRetentionEnv.dryRun,
        )

    fun cleanUpEvakaUsersOfDeletedPersons(db: Database.Connection, clock: EvakaClock) {
        deleteOrAnonymiseEvakaUsersOfDeletedPersons(db, clock)
    }
}
