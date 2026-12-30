// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.shared

import java.util.UUID
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.KeyDeserializer
import tools.jackson.databind.annotation.JsonDeserialize
import tools.jackson.databind.annotation.JsonSerialize
import tools.jackson.databind.util.StdConverter

sealed interface DatabaseTable {
    sealed class Absence : DatabaseTable

    sealed class AbsenceApplication : DatabaseTable

    sealed class Application : DatabaseTable

    sealed class ApplicationNote : DatabaseTable

    sealed class CaseProcess : DatabaseTable

    sealed class Area : DatabaseTable

    sealed class AssistanceAction : DatabaseTable

    sealed class AssistanceActionOption : DatabaseTable

    sealed class AssistanceFactor : DatabaseTable

    sealed class AssistanceNeedVoucherCoefficient : DatabaseTable

    sealed class Attachment : DatabaseTable

    sealed class AttendanceReservation : DatabaseTable

    sealed class BackupCare : DatabaseTable

    sealed class BackupPickup : DatabaseTable

    sealed class CalendarEvent : DatabaseTable

    sealed class CalendarEventAttendee : DatabaseTable

    sealed class CalendarEventTime : DatabaseTable

    sealed class ChildAttendance : DatabaseTable

    sealed class ChildDailyNote : DatabaseTable

    sealed class ChildDocument : DatabaseTable

    sealed class ChildDocumentAttachment : DatabaseTable

    sealed class ChildDocumentDecision : DatabaseTable

    sealed class ChildDocumentPublishedVersion : DatabaseTable

    sealed class ChildDocumentPublishedVersionAttachment : DatabaseTable

    sealed class ChildImage : DatabaseTable

    sealed class ChildStickyNote : DatabaseTable

    sealed class CitizenPasskey : DatabaseTable

    sealed class CitizenPushSubscription : DatabaseTable

    sealed class ClubTerm : DatabaseTable

    sealed class GroupNote : DatabaseTable

    sealed class DailyServiceTime : DatabaseTable

    sealed class DailyServiceTimeNotification : DatabaseTable

    sealed class Daycare : DatabaseTable

    sealed class DaycareAssistance : DatabaseTable

    sealed class DaycareCaretaker : DatabaseTable

    sealed class Decision : DatabaseTable

    sealed class DecisionGenericReasoning : DatabaseTable

    sealed class DecisionIndividualReasoning : DatabaseTable

    sealed class DocumentProcess : DatabaseTable

    sealed class DocumentTemplate : DatabaseTable

    sealed class Employee : DatabaseTable

    sealed class EmployeePin : DatabaseTable

    sealed class EvakaUser : DatabaseTable

    sealed class FamilyContact : DatabaseTable

    sealed class FeeAlteration : DatabaseTable

    sealed class FeeDecision : DatabaseTable

    sealed class FeeDecisionChild : DatabaseTable

    sealed class FeeThresholds : DatabaseTable

    sealed class FinanceNote : DatabaseTable

    sealed class FosterParent : DatabaseTable

    sealed class Group : DatabaseTable

    sealed class GroupPlacement : DatabaseTable

    sealed class HolidayPeriod : DatabaseTable

    sealed class HolidayQuestionnaire : DatabaseTable

    sealed class HolidayQuestionnaireAnswer : DatabaseTable

    sealed class Income : DatabaseTable

    sealed class IncomeNotification : DatabaseTable

    sealed class IncomeStatement : DatabaseTable

    sealed class Invoice : DatabaseTable

    sealed class InvoiceCorrection : DatabaseTable

    sealed class InvoiceRow : DatabaseTable

    sealed class KoskiStudyRight : DatabaseTable

    sealed class KoskiUploadError : DatabaseTable

    sealed class Message : DatabaseTable

    sealed class MessageAccount : DatabaseTable

    sealed class MessageContent : DatabaseTable

    sealed class MessageDraft : DatabaseTable

    sealed class MessageRecipients : DatabaseTable

    sealed class MessageThread : DatabaseTable

    sealed class McpAuthorization : DatabaseTable

    sealed class McpClient : DatabaseTable

    sealed class McpTestDataBatch : DatabaseTable

    sealed class MessageThreadFolder : DatabaseTable

    sealed class MobileDevice : DatabaseTable

    sealed class NekkuSpecialDietChoice : DatabaseTable

    sealed class OtherAssistanceMeasure : DatabaseTable

    sealed class OutOfOffice : DatabaseTable

    sealed class Pairing : DatabaseTable

    // Actually fridge_child
    sealed class Parentship : DatabaseTable

    // Actually fridge_partner
    sealed class Partnership : DatabaseTable

    sealed class Payment : DatabaseTable

    sealed class PedagogicalDocument : DatabaseTable

    sealed class Person : DatabaseTable

    sealed class PersonEmailVerification : DatabaseTable

    sealed class Placement : DatabaseTable

    sealed class PlacementPlan : DatabaseTable

    sealed class PlacementDraft : DatabaseTable

    sealed class PreschoolAssistance : DatabaseTable

    sealed class PreschoolTerm : DatabaseTable

    sealed class ServiceApplication : DatabaseTable

    sealed class ServiceNeed : DatabaseTable

    sealed class ServiceNeedOption : DatabaseTable

    sealed class ServiceNeedOptionVoucherValue : DatabaseTable

    sealed class StaffAttendance : DatabaseTable

    sealed class StaffAttendanceRealtime : DatabaseTable

    sealed class StaffAttendanceExternal : DatabaseTable

    sealed class StaffAttendancePlan : DatabaseTable

    sealed class StaffOccupancyCoefficient : DatabaseTable

    sealed class TitaniaErrors : DatabaseTable

    sealed class VoucherValueDecision : DatabaseTable

    sealed class VoucherValueReportDecision : DatabaseTable

    sealed class VardaState : DatabaseTable

    sealed class SfiMessage : DatabaseTable

    sealed class SfiMessageEvent : DatabaseTable
}

typealias AbsenceId = Id<DatabaseTable.Absence>

typealias AbsenceApplicationId = Id<DatabaseTable.AbsenceApplication>

typealias ApplicationId = Id<DatabaseTable.Application>

typealias ApplicationNoteId = Id<DatabaseTable.ApplicationNote>

typealias AreaId = Id<DatabaseTable.Area>

typealias CaseProcessId = Id<DatabaseTable.CaseProcess>

typealias AssistanceActionId = Id<DatabaseTable.AssistanceAction>

typealias AssistanceActionOptionId = Id<DatabaseTable.AssistanceActionOption>

typealias AssistanceFactorId = Id<DatabaseTable.AssistanceFactor>

typealias AssistanceNeedVoucherCoefficientId = Id<DatabaseTable.AssistanceNeedVoucherCoefficient>

typealias AttachmentId = Id<DatabaseTable.Attachment>

typealias AttendanceReservationId = Id<DatabaseTable.AttendanceReservation>

typealias BackupCareId = Id<DatabaseTable.BackupCare>

typealias BackupPickupId = Id<DatabaseTable.BackupPickup>

typealias CalendarEventAttendeeId = Id<DatabaseTable.CalendarEventAttendee>

typealias CalendarEventId = Id<DatabaseTable.CalendarEvent>

typealias CalendarEventTimeId = Id<DatabaseTable.CalendarEventTime>

typealias ChildAttendanceId = Id<DatabaseTable.ChildAttendance>

typealias ChildDailyNoteId = Id<DatabaseTable.ChildDailyNote>

typealias ChildDocumentId = Id<DatabaseTable.ChildDocument>

typealias ChildDocumentAttachmentId = Id<DatabaseTable.ChildDocumentAttachment>

typealias ChildDocumentDecisionId = Id<DatabaseTable.ChildDocumentDecision>

typealias ChildDocumentPublishedVersionId = Id<DatabaseTable.ChildDocumentPublishedVersion>

typealias ChildDocumentPublishedVersionAttachmentId =
    Id<DatabaseTable.ChildDocumentPublishedVersionAttachment>

typealias ChildId = Id<DatabaseTable.Person>

typealias ChildImageId = Id<DatabaseTable.ChildImage>

typealias ChildStickyNoteId = Id<DatabaseTable.ChildStickyNote>

typealias CitizenPasskeyId = Id<DatabaseTable.CitizenPasskey>

typealias CitizenPushSubscriptionId = Id<DatabaseTable.CitizenPushSubscription>

typealias ClubTermId = Id<DatabaseTable.ClubTerm>

typealias DailyServiceTimeNotificationId = Id<DatabaseTable.DailyServiceTimeNotification>

typealias DailyServiceTimesId = Id<DatabaseTable.DailyServiceTime>

typealias DaycareAssistanceId = Id<DatabaseTable.DaycareAssistance>

typealias DaycareCaretakerId = Id<DatabaseTable.DaycareCaretaker>

typealias DaycareId = Id<DatabaseTable.Daycare>

typealias DecisionId = Id<DatabaseTable.Decision>

typealias DecisionGenericReasoningId = Id<DatabaseTable.DecisionGenericReasoning>

typealias DecisionIndividualReasoningId = Id<DatabaseTable.DecisionIndividualReasoning>

typealias DocumentProcessId = Id<DatabaseTable.DocumentProcess>

typealias DocumentTemplateId = Id<DatabaseTable.DocumentTemplate>

typealias EmployeeId = Id<DatabaseTable.Employee>

typealias EmployeePinId = Id<DatabaseTable.EmployeePin>

typealias EvakaUserId = Id<DatabaseTable.EvakaUser>

typealias FamilyContactId = Id<DatabaseTable.FamilyContact>

typealias FeeAlterationId = Id<DatabaseTable.FeeAlteration>

typealias FeeDecisionId = Id<DatabaseTable.FeeDecision>

typealias FeeDecisionChildId = Id<DatabaseTable.FeeDecisionChild>

typealias FeeThresholdsId = Id<DatabaseTable.FeeThresholds>

typealias FinanceNoteId = Id<DatabaseTable.FinanceNote>

typealias FosterParentId = Id<DatabaseTable.FosterParent>

typealias GroupId = Id<DatabaseTable.Group>

typealias GroupNoteId = Id<DatabaseTable.GroupNote>

typealias GroupPlacementId = Id<DatabaseTable.GroupPlacement>

typealias HolidayPeriodId = Id<DatabaseTable.HolidayPeriod>

typealias HolidayQuestionnaireId = Id<DatabaseTable.HolidayQuestionnaire>

typealias HolidayQuestionnaireAnswerId = Id<DatabaseTable.HolidayQuestionnaireAnswer>

typealias IncomeId = Id<DatabaseTable.Income>

typealias IncomeNotificationId = Id<DatabaseTable.IncomeNotification>

typealias IncomeStatementId = Id<DatabaseTable.IncomeStatement>

typealias InvoiceCorrectionId = Id<DatabaseTable.InvoiceCorrection>

typealias InvoiceId = Id<DatabaseTable.Invoice>

typealias InvoiceRowId = Id<DatabaseTable.InvoiceRow>

typealias KoskiStudyRightId = Id<DatabaseTable.KoskiStudyRight>

typealias KoskiUploadErrorId = Id<DatabaseTable.KoskiUploadError>

typealias MessageAccountId = Id<DatabaseTable.MessageAccount>

typealias MessageContentId = Id<DatabaseTable.MessageContent>

typealias MessageDraftId = Id<DatabaseTable.MessageDraft>

typealias MessageId = Id<DatabaseTable.Message>

typealias MessageRecipientId = Id<DatabaseTable.MessageRecipients>

typealias McpAuthorizationId = Id<DatabaseTable.McpAuthorization>

typealias McpClientId = Id<DatabaseTable.McpClient>

typealias McpTestDataBatchId = Id<DatabaseTable.McpTestDataBatch>

typealias MessageThreadFolderId = Id<DatabaseTable.MessageThreadFolder>

typealias MessageThreadId = Id<DatabaseTable.MessageThread>

typealias MobileDeviceId = Id<DatabaseTable.MobileDevice>

typealias OtherAssistanceMeasureId = Id<DatabaseTable.OtherAssistanceMeasure>

typealias OutOfOfficeId = Id<DatabaseTable.OutOfOffice>

typealias PairingId = Id<DatabaseTable.Pairing>

typealias ParentshipId = Id<DatabaseTable.Parentship>

typealias PartnershipId = Id<DatabaseTable.Partnership>

typealias PaymentId = Id<DatabaseTable.Payment>

typealias PedagogicalDocumentId = Id<DatabaseTable.PedagogicalDocument>

typealias PersonId = Id<DatabaseTable.Person>

typealias PersonEmailVerificationId = Id<DatabaseTable.PersonEmailVerification>

typealias PlacementId = Id<DatabaseTable.Placement>

typealias PlacementPlanId = Id<DatabaseTable.PlacementPlan>

typealias PreschoolAssistanceId = Id<DatabaseTable.PreschoolAssistance>

typealias PreschoolTermId = Id<DatabaseTable.PreschoolTerm>

typealias ServiceApplicationId = Id<DatabaseTable.ServiceApplication>

typealias ServiceNeedId = Id<DatabaseTable.ServiceNeed>

typealias ServiceNeedOptionId = Id<DatabaseTable.ServiceNeedOption>

typealias ServiceNeedOptionVoucherValueId = Id<DatabaseTable.ServiceNeedOptionVoucherValue>

typealias StaffAttendanceExternalId = Id<DatabaseTable.StaffAttendanceExternal>

typealias StaffAttendanceId = Id<DatabaseTable.StaffAttendance>

typealias StaffAttendancePlanId = Id<DatabaseTable.StaffAttendancePlan>

typealias StaffAttendanceRealtimeId = Id<DatabaseTable.StaffAttendanceRealtime>

typealias StaffOccupancyCoefficientId = Id<DatabaseTable.StaffOccupancyCoefficient>

typealias TitaniaErrorId = Id<DatabaseTable.TitaniaErrors>

typealias VardaStateId = Id<DatabaseTable.VardaState>

typealias VoucherValueDecisionId = Id<DatabaseTable.VoucherValueDecision>

typealias SfiMessageId = Id<DatabaseTable.SfiMessage>

typealias SfiMessageEventId = Id<DatabaseTable.SfiMessageEvent>

@JsonSerialize(converter = Id.ToJson::class)
@JsonDeserialize(converter = Id.FromJson::class, keyUsing = Id.KeyFromJson::class)
data class Id<out T : DatabaseTable>(val raw: UUID) : Comparable<Id<*>> {
    override fun toString(): String = raw.toString()

    override fun compareTo(other: Id<*>): Int = this.raw.compareTo(other.raw)

    class FromJson<T> : StdConverter<UUID, Id<*>>() {
        override fun convert(value: UUID): Id<DatabaseTable> = Id(value)
    }

    class ToJson : StdConverter<Id<*>, UUID>() {
        override fun convert(value: Id<*>): UUID = value.raw
    }

    class KeyFromJson : KeyDeserializer() {
        override fun deserializeKey(key: String, ctxt: DeserializationContext): Any =
            Id<DatabaseTable>(UUID.fromString(key))
    }
}
