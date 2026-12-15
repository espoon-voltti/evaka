// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.shared.async

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonTypeInfo
import evaka.core.application.ApplicationType
import evaka.core.application.PlacementToolData
import evaka.core.calendarevent.CalendarEventTime
import evaka.core.daycare.domain.Language
import evaka.core.document.childdocument.ChildDocumentNotificationType
import evaka.core.invoicing.service.IncomeNotificationType
import evaka.core.koski.KoskiStudyRightKey
import evaka.core.nekku.NekkuSpecialDietChoices
import evaka.core.sficlient.SfiMessage
import evaka.core.shared.*
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.specialdiet.SpecialDiet
import evaka.core.vtj.mutpa.MutpaModification
import evaka.core.webpush.CitizenPushNotification
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.reflect.KClass

data class AsyncJobType<T : AsyncJobPayload>(val payloadClass: KClass<T>) {
    val name: String = payloadClass.simpleName!!

    override fun toString(): String = name

    companion object {
        fun <T : AsyncJobPayload> ofPayload(payload: T): AsyncJobType<T> =
            AsyncJobType(payload.javaClass.kotlin)
    }
}

interface AsyncJobPayload {
    val user: AuthenticatedUser?
}

sealed interface AsyncJob : AsyncJobPayload {
    /**
     * The earlier name of [MutpaModificationsRefresh]. The class name is stored in
     * `async_job.type`, so this class is kept to run the jobs that older versions planned.
     */
    data class DvvModificationsRefresh(
        @Deprecated("Ignored. Present only in jobs planned by older versions")
        val ssns: List<String>? = null,
        val requestingUserId: UUID,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data object MutpaModificationsRefresh : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class GarbageCollectPairing(val pairingId: PairingId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendApplicationEmail(
        val guardianId: PersonId,
        val language: Language,
        val type: ApplicationType = ApplicationType.DAYCARE,
        val sentWithinPreschoolApplicationPeriod: Boolean? = null,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendPendingDecisionNotification(
        val guardianId: PersonId,
        val language: String?,
        val decisionIds: List<DecisionId>,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendMessageNotificationEmail(
        val threadId: MessageThreadId,
        val messageId: MessageId,
        val senderId: MessageAccountId,
        val recipientId: MessageAccountId,
        val messageRecipientId: MessageRecipientId,
        val personId: PersonId,
        val language: Language,
        val urgent: Boolean = false,
        val applicationId: ApplicationId? = null,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendMessagePushNotification(
        val recipient: MessageRecipientId,
        val device: MobileDeviceId,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendCitizenMessagePushNotification(
        val recipient: MessageRecipientId,
        val subscription: CitizenPushSubscriptionId,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendCitizenPushNotification(
        val subscription: CitizenPushSubscriptionId,
        val notification: CitizenPushNotification,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendMessageDeletionSenderEmail(val contentId: MessageContentId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendMessageDeletionNotificationEmail(
        val contentId: MessageContentId,
        val recipientEmail: String,
        val recipientLabel: String,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendAbsencePushNotification(val absenceId: AbsenceId, val device: MobileDeviceId) :
        AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    enum class CalendarEventReservationNotificationType {
        RESERVED,
        CANCELLED,
    }

    data class SendCalendarEventReservationPushNotification(
        val device: MobileDeviceId,
        val groupId: GroupId,
        val type: CalendarEventReservationNotificationType,
        val date: LocalDate,
        val startTime: LocalTime,
        val endTime: LocalTime,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class UploadToKoski(val key: KoskiStudyRightKey) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class NotifyDecisionCreated(
        val decisionId: DecisionId,
        override val user: AuthenticatedUser,
        val sendAsMessage: Boolean,
        val skipGuardianApproval: Boolean,
    ) : AsyncJob

    data class SendDecision(
        val decisionId: DecisionId,
        val skipGuardianApproval: Boolean? = false,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class NotifyFeeDecisionApproved(val decisionId: FeeDecisionId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class NotifyFeeDecisionPdfGenerated(val decisionId: FeeDecisionId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class NotifyVoucherValueDecisionApproved(val decisionId: VoucherValueDecisionId) :
        AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class NotifyVoucherValueDecisionPdfGenerated(val decisionId: VoucherValueDecisionId) :
        AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class InitializeFamilyFromApplication(
        val applicationId: ApplicationId,
        override val user: AuthenticatedUser,
    ) : AsyncJob

    data class RunScheduledJob(val job: String) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class RunNightlyJob(val job: String) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class GenerateFinanceDecisions
    private constructor(val person: Person, val dateRange: DateRange) : AsyncJob {
        override val user: AuthenticatedUser? = null

        companion object {
            fun forAdult(
                personId: PersonId,
                dateRange: DateRange,
                skipPropagation: Boolean? = false,
            ) = GenerateFinanceDecisions(Person.Adult(personId, skipPropagation), dateRange)

            fun forChild(personId: ChildId, dateRange: DateRange) =
                GenerateFinanceDecisions(Person.Child(personId), dateRange)
        }

        @JsonTypeInfo(use = JsonTypeInfo.Id.DEDUCTION)
        sealed class Person {
            data class Adult(val adultId: PersonId, val skipPropagation: Boolean? = false) :
                Person()

            data class Child(val childId: ChildId) : Person()
        }
    }

    data class SendPedagogicalDocumentNotificationEmail(
        val pedagogicalDocumentId: PedagogicalDocumentId,
        val recipientId: PersonId,
        val language: Language,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendChildDocumentNotificationEmail(
        val documentId: ChildDocumentId,
        val childId: ChildId,
        val recipientId: PersonId,
        val language: Language,
        val notificationType: ChildDocumentNotificationType =
            ChildDocumentNotificationType.BASIC_DOCUMENT,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendPatuReport(val dateRange: DateRange) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class CreateChildDocumentPdf(
        val documentId: ChildDocumentId,
        val versionNumber: Int? = null,
        override val user: AuthenticatedUser? = null,
    ) : AsyncJob

    data class SendChildDocumentDecisionSfiMessage(
        val documentId: ChildDocumentId,
        val versionNumber: Int,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class DeleteChildDocumentPdf(val key: String) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class DeleteChildImage(val imageId: ChildImageId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class DeleteDecisionPdf(val key: String) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class DeleteFeeDecisionPdf(val key: String) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class DeleteVoucherValueDecisionPdf(val key: String) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data object DeleteExpiredMessages : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class DeleteExpiredPersonData(
        val personId: PersonId,
        val dryRun: Boolean,
        val optimized: Boolean? = true,
        val skipIfStartedAfter: HelsinkiDateTime? = null,
        val mockNow: HelsinkiDateTime? = null,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendCalendarEventDigestEmail(
        val parentId: PersonId,
        val language: Language,
        val events: List<CalendarEventId>,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    /**
     * With [modifications], the job also compares the result of the VTJ refresh with the result of
     * applying the modifications.
     */
    data class UpdateFromVtj(
        val ssn: String,
        val modifications: List<MutpaModification>? = null,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SyncMissingVtjRelations(val personIds: List<PersonId>) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    /** Retries one person of a [SyncMissingVtjRelations] batch that could not be saved. */
    data class SyncMissingVtjRelationsOfPerson(val personId: PersonId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendMissingReservationsReminder(val guardian: PersonId, val range: FiniteDateRange) :
        AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendMissingHolidayReservationsReminder(
        val guardian: PersonId,
        val holidayRange: FiniteDateRange,
        /** Null only in jobs queued before the field existed; such jobs send no push */
        val reservationDeadline: LocalDate? = null,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class UpdateMessageThreadRecipients(
        val threadId: MessageThreadId,
        val recipientIds: Set<MessageAccountId>,
        val sentAt: HelsinkiDateTime,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class MarkMessagesAsSent(
        val messageContentId: MessageContentId,
        val sentAt: HelsinkiDateTime,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendMessage(val message: SfiMessage) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class VardaUpdateChild(val childId: ChildId, val dryRun: Boolean = false) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendOutdatedIncomeNotificationEmail(
        val guardianId: PersonId,
        val type: IncomeNotificationType,
        val incomeExpirationDate: LocalDate? = null,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class CreateExpiredIncome(val guardianId: PersonId, val incomeExpirationDate: LocalDate) :
        AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendNewCustomerIncomeNotificationEmail(val guardianId: PersonId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class DeleteAttachment(val attachmentId: AttachmentId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendJamixOrder(val customerNumber: Int, val customerId: Int, val date: LocalDate) :
        AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendNewDecisionEmail(val applicationId: ApplicationId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendNewFeeDecisionEmail(
        val decisionId: FeeDecisionId,
        val recipientId: PersonId? = null,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendNewVoucherValueDecisionEmail(
        val decisionId: VoucherValueDecisionId,
        val recipientId: PersonId? = null,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendDiscussionSurveyReservationEmail(
        val recipientId: PersonId,
        val childId: ChildId,
        val language: Language,
        val calendarEventTime: CalendarEventTime,
        val eventTitle: String,
        val reservedByCitizen: Boolean = false,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    /** [cancelledByCitizen] is false when staff cancelled the reservation */
    data class SendDiscussionSurveyReservationCancellationEmail(
        val recipientId: PersonId,
        val childId: ChildId,
        val language: Language,
        val calendarEventTime: CalendarEventTime,
        val eventTitle: String,
        val cancelledByCitizen: Boolean = false,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendDiscussionSurveyCreationNotificationEmail(
        val recipientId: PersonId,
        val eventId: CalendarEventId,
        val language: Language,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendDiscussionReservationReminderEmail(
        val recipientId: PersonId,
        val recipientLanguage: Language,
        val eventTimeId: CalendarEventTimeId,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    class SyncJamixDiets : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    class SyncNekkuCustomers : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    class SyncNekkuSpecialDiets : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    class SyncNekkuProducts : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendNekkuOrder(val groupId: GroupId, val date: LocalDate) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendNekkuCustomerNumberNullificationWarningEmail(
        val unitId: DaycareId,
        val employeeId: EmployeeId,
        val groupNames: List<String>,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendNekkuSpecialDietRemovalWarningEmail(
        val unitId: DaycareId,
        val employeeId: EmployeeId,
        val childrenByGroup: Map<String, Map<ChildId, List<NekkuSpecialDietChoices>>>,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendNekkuOrderFailureWarningEmail(
        val groupId: GroupId,
        val groupName: String,
        val orderDate: LocalDate,
        val employeeId: EmployeeId,
        val errorMessage: String,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class CleanNekkuOrdersReport(val cutOffDate: LocalDate) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendAbsenceApplicationDecidedEmail(val absenceApplicationId: AbsenceApplicationId) :
        AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendServiceApplicationDecidedEmail(val serviceApplicationId: ServiceApplicationId) :
        AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendNewBrowserLoginEmail(val personId: PersonId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendSpecialDietNullificationWarningEmail(
        val unitId: DaycareId,
        val employeeId: EmployeeId,
        val diets: List<Pair<ChildId, SpecialDiet>>,
    ) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    @JsonIgnoreProperties("partTimeServiceNeedOption") // only present in old jobs
    data class PlacementTool(
        override val user: AuthenticatedUser,
        val data: PlacementToolData,
        val defaultServiceNeedOption: ServiceNeedOptionId?,
        val nextPreschoolTerm: PreschoolTermId,
    ) : AsyncJob

    @JsonIgnoreProperties("partTimeServiceNeedOption") // only present in old jobs
    data class PlacementToolFromSSN(
        override val user: AuthenticatedUser,
        val ssn: String,
        val preschoolId: DaycareId,
        val defaultServiceNeedOption: ServiceNeedOptionId?,
        val nextPreschoolTerm: PreschoolTermId,
    ) : AsyncJob

    data class InvoiceCorrectionMigration(val invoiceCorrectionId: InvoiceCorrectionId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class DeletePersonalDevicesIfNeeded(val employeeId: EmployeeId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendConfirmationCodeEmail(val id: PersonEmailVerificationId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendPasswordChangedEmail(val personId: PersonId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendPasskeyAddedEmail(val personId: PersonId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendPasskeyRemovedEmail(val personId: PersonId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendWeakCredentialsRemovedEmail(val personId: PersonId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class SendEmailChangedEmail(val personId: PersonId, val oldEmail: String) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class ArchiveDecision(
        val decisionId: DecisionId,
        override val user: AuthenticatedUser? = null,
    ) : AsyncJob

    data class ArchiveFeeDecision(
        val feeDecisionId: FeeDecisionId,
        override val user: AuthenticatedUser? = null,
    ) : AsyncJob

    data class ArchiveVoucherValueDecision(
        val voucherValueDecisionId: VoucherValueDecisionId,
        override val user: AuthenticatedUser? = null,
    ) : AsyncJob

    data class ArchiveChildDocument(
        val documentId: ChildDocumentId,
        override val user: AuthenticatedUser? = null,
    ) : AsyncJob

    data class MigrateMunicipalMessageThreads(val batchSize: Int) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    class PlanEnivelPush : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    data class PushChildToEnivel(val childId: ChildId) : AsyncJob {
        override val user: AuthenticatedUser? = null
    }

    companion object {
        val main =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "main"),
                AsyncJobPool.Config(concurrency = 4),
                setOf(
                    CreateChildDocumentPdf::class,
                    CreateExpiredIncome::class,
                    DeleteAttachment::class,
                    DeleteChildDocumentPdf::class,
                    DeleteChildImage::class,
                    DeleteDecisionPdf::class,
                    DeleteExpiredMessages::class,
                    DeleteFeeDecisionPdf::class,
                    DeletePersonalDevicesIfNeeded::class,
                    DeleteVoucherValueDecisionPdf::class,
                    DvvModificationsRefresh::class,
                    GarbageCollectPairing::class,
                    GenerateFinanceDecisions::class,
                    InitializeFamilyFromApplication::class,
                    InvoiceCorrectionMigration::class,
                    MigrateMunicipalMessageThreads::class,
                    MutpaModificationsRefresh::class,
                    NotifyDecisionCreated::class,
                    NotifyFeeDecisionApproved::class,
                    NotifyFeeDecisionPdfGenerated::class,
                    NotifyVoucherValueDecisionApproved::class,
                    NotifyVoucherValueDecisionPdfGenerated::class,
                    PlacementTool::class,
                    PlacementToolFromSSN::class,
                    RunScheduledJob::class,
                    SendChildDocumentDecisionSfiMessage::class,
                    SendDecision::class,
                    SendJamixOrder::class,
                    SendNekkuOrder::class,
                    SendPatuReport::class,
                    SyncJamixDiets::class,
                    SyncNekkuCustomers::class,
                    SyncNekkuProducts::class,
                    SyncNekkuSpecialDiets::class,
                    SyncMissingVtjRelations::class,
                    SyncMissingVtjRelationsOfPerson::class,
                    CleanNekkuOrdersReport::class,
                    UpdateFromVtj::class,
                    UploadToKoski::class,
                ),
            )
        val nightly =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "nightly"),
                AsyncJobPool.Config(concurrency = 1),
                setOf(RunNightlyJob::class),
            )
        val email =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "email"),
                AsyncJobPool.Config(concurrency = 1),
                setOf(
                    SendAbsenceApplicationDecidedEmail::class,
                    SendApplicationEmail::class,
                    SendCalendarEventDigestEmail::class,
                    SendChildDocumentNotificationEmail::class,
                    SendConfirmationCodeEmail::class,
                    SendDiscussionReservationReminderEmail::class,
                    SendDiscussionSurveyCreationNotificationEmail::class,
                    SendDiscussionSurveyReservationCancellationEmail::class,
                    SendDiscussionSurveyReservationEmail::class,
                    SendEmailChangedEmail::class,
                    SendMessageDeletionNotificationEmail::class,
                    SendMessageDeletionSenderEmail::class,
                    SendMessageNotificationEmail::class,
                    SendMissingHolidayReservationsReminder::class,
                    SendMissingReservationsReminder::class,
                    SendNekkuCustomerNumberNullificationWarningEmail::class,
                    SendNekkuSpecialDietRemovalWarningEmail::class,
                    SendNekkuOrderFailureWarningEmail::class,
                    SendNewBrowserLoginEmail::class,
                    SendNewCustomerIncomeNotificationEmail::class,
                    SendNewDecisionEmail::class,
                    SendNewFeeDecisionEmail::class,
                    SendNewVoucherValueDecisionEmail::class,
                    SendOutdatedIncomeNotificationEmail::class,
                    SendPasskeyAddedEmail::class,
                    SendPasskeyRemovedEmail::class,
                    SendPasswordChangedEmail::class,
                    SendPedagogicalDocumentNotificationEmail::class,
                    SendPendingDecisionNotification::class,
                    SendServiceApplicationDecidedEmail::class,
                    SendSpecialDietNullificationWarningEmail::class,
                    SendWeakCredentialsRemovedEmail::class,
                ),
            )
        val urgent =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "urgent"),
                AsyncJobPool.Config(concurrency = 4),
                setOf(
                    MarkMessagesAsSent::class,
                    SendAbsencePushNotification::class,
                    SendCalendarEventReservationPushNotification::class,
                    SendMessagePushNotification::class,
                    UpdateMessageThreadRecipients::class,
                ),
            )
        val citizenPush =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "citizenPush"),
                AsyncJobPool.Config(concurrency = 4),
                setOf(
                    SendCitizenMessagePushNotification::class,
                    SendCitizenPushNotification::class,
                ),
            )
        val suomiFi =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "suomiFi"),
                AsyncJobPool.Config(concurrency = 1),
                setOf(SendMessage::class),
            )
        val varda =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "varda"),
                AsyncJobPool.Config(concurrency = 1),
                setOf(VardaUpdateChild::class),
            )
        val dataRetention =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "dataRetention"),
                AsyncJobPool.Config(concurrency = 1),
                setOf(DeleteExpiredPersonData::class),
            )
        val archival =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "archival"),
                AsyncJobPool.Config(concurrency = 4),
                setOf(
                    ArchiveDecision::class,
                    ArchiveFeeDecision::class,
                    ArchiveVoucherValueDecision::class,
                    ArchiveChildDocument::class,
                ),
            )
        val enivel =
            AsyncJobRunner.Pool(
                AsyncJobPool.Id(AsyncJob::class, "enivel"),
                AsyncJobPool.Config(concurrency = 1),
                setOf(PlanEnivelPush::class, PushChildToEnivel::class),
            )
    }
}

data class JobParams<T : AsyncJobPayload>(
    val payload: T,
    val retryCount: Int,
    val retryInterval: Duration,
    val runAt: HelsinkiDateTime,
)

data class ClaimedJobRef<T : AsyncJobPayload>(
    val jobId: UUID,
    val jobType: AsyncJobType<T>,
    val txId: Long,
    val remainingAttempts: Int,
    val initialRetryCount: Int?,
)

data class WorkPermit(val availableAt: HelsinkiDateTime)
