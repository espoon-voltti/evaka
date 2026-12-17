// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.dataremoval

import evaka.core.dataremoval.DateColumnType.FINITE_DATE_RANGE_END
import evaka.core.dataremoval.DateColumnType.TIMESTAMP_WITH_TIME_ZONE
import evaka.core.dataremoval.DateSource.GraphTableColumn
import evaka.core.dataremoval.DateSource.OwnColumn
import evaka.core.dataremoval.ExpirationRule.After
import evaka.core.dataremoval.ExpirationRule.AllOf
import evaka.core.dataremoval.ExpirationRule.Always
import evaka.core.dataremoval.ExpirationRule.AnyOf
import evaka.core.dataremoval.ExpirationRule.Coalesce
import evaka.core.dataremoval.ExpirationRule.Never
import evaka.core.dataremoval.Handler.ADULT
import evaka.core.dataremoval.Handler.CHILD
import evaka.core.dataremoval.Integration.KOSKI
import evaka.core.dataremoval.Integration.VARDA
import evaka.core.invoicing.domain.FINANCE_FREEZE_PERIOD
import evaka.core.invoicing.domain.financeInputTables
import evaka.core.koski.KOSKI_INPUT_TABLES
import evaka.core.shared.ChildImageId
import evaka.core.shared.DatabaseTable
import evaka.core.shared.async.AsyncJob
import evaka.core.varda.VARDA_INPUT_TABLES
import java.time.Period

/** A month past the finance freeze, so that nothing the generator still reads is deleted */
val FINANCE_FREEZE_WITH_MARGIN: Period = FINANCE_FREEZE_PERIOD.plusMonths(1)

private val oneMonth = Period.ofMonths(1)
private val twoMonths = Period.ofMonths(2)
private val oneYear = Period.ofYears(1)
private val fiveYears = Period.ofYears(5)
private val sixYears = Period.ofYears(6)
private val tenYears = Period.ofYears(10)

private val lastPlacementEnd = GraphTableColumn("placement", "end_date")

private val oneYearAfterLastPlacement = After(oneYear, lastPlacementEnd)
private val fiveYearsAfterLastPlacement = After(fiveYears, lastPlacementEnd)
private val tenYearsAfterLastPlacement = After(tenYears, lastPlacementEnd)

// The rules of the tables that wait for archival, apart from that wait, for the overrides of the
// municipalities that do not archive them

val decisionRetentionBeforeArchival: ExpirationRule =
    AllOf(
        Coalesce(tenYearsAfterLastPlacement, After(Period.ZERO, decisionRetentionEnd)),
        AnyOf(
            Coalesce(
                After(oneYear, OwnColumn("sent_date")),
                After(oneYear, OwnColumn("created", TIMESTAMP_WITH_TIME_ZONE)),
            ),
            notWhileDecisionPending,
        ),
    )

val childDocumentRetentionBeforeArchival: ExpirationRule =
    Coalesce(
        After(Period.ZERO, childDocumentRetentionEnd),
        After(tenYears, OwnColumn("status_modified_at", TIMESTAMP_WITH_TIME_ZONE)),
    )

val voucherValueDecisionRetentionBeforeArchival: ExpirationRule =
    Coalesce(tenYearsAfterLastPlacement, After(tenYears, OwnColumn("valid_to")))

val feeDecisionRetentionBeforeArchival: ExpirationRule =
    After(tenYears, feeDecisionChildrenPlacementOrValidityEnd)

/**
 * The tables whose rows the algorithm deletes or waits for, and their expiration rules, with the
 * municipality's overrides applied
 */
fun buildDataRetentionSchema(
    valueDecisionCapacityFactorEnabled: Boolean,
    overrides: DataRetentionOverrides,
): SchemaDefinition {
    val tables =
        listOf(
            HandledTable(
                name = "person",
                handledBy = ADULT,
                references = emptyList(),
                auditIdType = DatabaseTable.Person::class,
                expirationRule =
                    Coalesce(
                        After(oneYear, OwnColumn("last_login", TIMESTAMP_WITH_TIME_ZONE)),
                        After(oneYear, OwnColumn("created", TIMESTAMP_WITH_TIME_ZONE)),
                    ),
                safeForIntegrations = setOf(KOSKI, VARDA),
            ),
            HandledTable(
                name = "child",
                handledBy = CHILD,
                references = listOf(primaryReference("id", referencedTable = "person")),
                auditIdType = DatabaseTable.Person::class,
                expirationRule =
                    After(
                        twoMonths,
                        GraphTableColumn("person", "created", TIMESTAMP_WITH_TIME_ZONE),
                    ),
                safeForIntegrations = setOf(KOSKI, VARDA),
            ),
            HandledTable(
                name = "placement",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("child_id", referencedTable = "child"),
                        optionalReference(
                            "source_application_id",
                            referencedTable = "application",
                            alsoNull = listOf("source"),
                        ),
                        optionalReference(
                            "source_service_application_id",
                            referencedTable = "service_application",
                            alsoNull = listOf("source"),
                        ),
                    ),
                auditIdType = DatabaseTable.Placement::class,
                expirationRule = After(tenYears, OwnColumn("end_date")),
                financeFreeze =
                    AllOf(
                        After(FINANCE_FREEZE_WITH_MARGIN, OwnColumn("end_date")),
                        After(FINANCE_THREAD_PLACEMENT_PERIOD, OwnColumn("end_date")),
                    ),
                safeForIntegrations = setOf(KOSKI, VARDA),
                deletedWithParent = true,
            ),
            HandledTable(
                name = "service_need",
                handledBy = CHILD,
                references =
                    listOf(primaryReference("placement_id", referencedTable = "placement")),
                auditIdType = DatabaseTable.ServiceNeed::class,
                expirationRule = Always,
                safeForIntegrations = setOf(VARDA),
                deletedWithParent = true,
            ),
            HandledTable(
                name = "daycare_group_placement",
                handledBy = CHILD,
                references =
                    listOf(primaryReference("daycare_placement_id", referencedTable = "placement")),
                auditIdType = DatabaseTable.GroupPlacement::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "backup_care",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.BackupCare::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "application",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("child_id", referencedTable = "child"),
                        secondaryReference("guardian_id", referencedTable = "person"),
                    ),
                auditIdType = DatabaseTable.Application::class,
                expirationRule =
                    AllOf(
                        Coalesce(
                            tenYearsAfterLastPlacement,
                            After(Period.ZERO, applicationRetentionEnd),
                        ),
                        AnyOf(
                            Coalesce(
                                After(oneYear, OwnColumn("sentdate")),
                                After(oneYear, OwnColumn("created_at", TIMESTAMP_WITH_TIME_ZONE)),
                            ),
                            notWhileApplicationPending,
                        ),
                    ),
                safeForIntegrations = setOf(VARDA),
            ),
            HandledTable(
                name = "application_note",
                handledBy = CHILD,
                references =
                    listOf(primaryReference("application_id", referencedTable = "application")),
                auditIdType = DatabaseTable.ApplicationNote::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "application_other_guardian",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("application_id", referencedTable = "application"),
                        secondaryReference("guardian_id", referencedTable = "person"),
                    ),
                identifiedByCols = listOf("application_id", "guardian_id"),
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "placement_plan",
                handledBy = CHILD,
                references =
                    listOf(primaryReference("application_id", referencedTable = "application")),
                auditIdType = DatabaseTable.PlacementPlan::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "placement_draft",
                handledBy = CHILD,
                references =
                    listOf(primaryReference("application_id", referencedTable = "application")),
                identifiedByCols = listOf("application_id"),
                auditIdType = DatabaseTable.PlacementDraft::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "decision",
                handledBy = CHILD,
                references =
                    listOf(primaryReference("application_id", referencedTable = "application")),
                auditIdType = DatabaseTable.Decision::class,
                expirationRule =
                    AllOf(decisionRetentionBeforeArchival, notWhileDecisionAwaitingArchival),
                safeForIntegrations = setOf(VARDA),
                deletedWithParent = true,
                asyncJobsPlannedOnDelete =
                    AsyncJobsOnDelete(listOf("document_key", "other_guardian_document_key")) { row
                        ->
                        row.valuesByColumn.values.filterNotNull().map {
                            AsyncJob.DeleteDecisionPdf(it)
                        }
                    },
            ),
            HandledTable(
                name = "koski_study_right",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.KoskiStudyRight::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "koski_upload_error",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.KoskiUploadError::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "varda_state",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.VardaState::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "child_images",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.ChildImage::class,
                expirationRule =
                    Coalesce(
                        After(oneMonth, lastPlacementEnd),
                        After(oneYear, OwnColumn("updated", TIMESTAMP_WITH_TIME_ZONE)),
                    ),
                asyncJobsPlannedOnDelete =
                    AsyncJobsOnDelete(emptyList()) { row ->
                        listOf(AsyncJob.DeleteChildImage(ChildImageId(row.id.single())))
                    },
            ),
            HandledTable(
                name = "child_document",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                independentRows = true,
                auditIdType = DatabaseTable.ChildDocument::class,
                expirationRule =
                    AllOf(
                        childDocumentRetentionBeforeArchival,
                        notWhileChildDocumentAwaitingArchival,
                    ),
                orphansToDelete =
                    listOf(
                        OutsideGraphReference(
                            referenceColumn = "decision_id",
                            referencedTable = "child_document_decision",
                            auditIdType = DatabaseTable.ChildDocumentDecision::class,
                        ),
                    ),
            ),
            HandledTable(
                name = "child_document_read",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("document_id", referencedTable = "child_document"),
                        secondaryReference("person_id", referencedTable = "person"),
                    ),
                identifiedByCols = listOf("document_id", "person_id"),
                independentRows = true,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "child_document_published_version",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("child_document_id", referencedTable = "child_document"),
                    ),
                independentRows = true,
                auditIdType = DatabaseTable.ChildDocumentPublishedVersion::class,
                expirationRule = Always,
                deletedWithParent = true,
                asyncJobsPlannedOnDelete =
                    AsyncJobsOnDelete(listOf("document_key")) { row ->
                        listOfNotNull(row.valuesByColumn["document_key"]).map {
                            AsyncJob.DeleteChildDocumentPdf(it)
                        }
                    },
            ),
            HandledTable(
                name = "child_document_attachment",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("document_id", referencedTable = "child_document"),
                        secondaryReference(
                            "attached_document_id",
                            referencedTable = "child_document",
                        ),
                    ),
                independentRows = true,
                auditIdType = DatabaseTable.ChildDocumentAttachment::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "child_document_published_version_attachment",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference(
                            "published_version_id",
                            referencedTable = "child_document_published_version",
                        ),
                        secondaryReference(
                            "attached_version_id",
                            referencedTable = "child_document_published_version",
                        ),
                    ),
                independentRows = true,
                auditIdType = DatabaseTable.ChildDocumentPublishedVersionAttachment::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "guardian",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("child_id", referencedTable = "child"),
                        secondaryReference("guardian_id", referencedTable = "person"),
                    ),
                identifiedByCols = listOf("guardian_id", "child_id"),
                expirationRule = Always,
                safeForIntegrations = setOf(VARDA),
                deletedWithParent = true,
            ),
            HandledTable(
                name = "foster_parent",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("child_id", referencedTable = "child"),
                        secondaryReference("parent_id", referencedTable = "person"),
                    ),
                auditIdType = DatabaseTable.FosterParent::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "guardian_blocklist",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("child_id", referencedTable = "child"),
                        secondaryReference("guardian_id", referencedTable = "person"),
                    ),
                identifiedByCols = listOf("guardian_id", "child_id"),
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "family_contact",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("child_id", referencedTable = "child"),
                        secondaryReference("contact_person_id", referencedTable = "person"),
                    ),
                auditIdType = DatabaseTable.FamilyContact::class,
                expirationRule = Coalesce(oneYearAfterLastPlacement, Always),
            ),
            HandledTable(
                name = "absence",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.Absence::class,
                expirationRule =
                    Coalesce(fiveYearsAfterLastPlacement, After(fiveYears, OwnColumn("date"))),
                financeFreeze = After(FINANCE_FREEZE_WITH_MARGIN, OwnColumn("date")),
                safeForIntegrations = setOf(KOSKI),
            ),
            HandledTable(
                name = "absence_application",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.AbsenceApplication::class,
                expirationRule =
                    Coalesce(fiveYearsAfterLastPlacement, After(oneYear, OwnColumn("start_date"))),
            ),
            HandledTable(
                name = "child_attendance",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.ChildAttendance::class,
                expirationRule =
                    Coalesce(fiveYearsAfterLastPlacement, After(fiveYears, OwnColumn("date"))),
            ),
            HandledTable(
                name = "attendance_reservation",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.AttendanceReservation::class,
                expirationRule =
                    Coalesce(fiveYearsAfterLastPlacement, After(fiveYears, OwnColumn("date"))),
            ),
            HandledTable(
                name = "daily_service_time",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.DailyServiceTime::class,
                expirationRule = Coalesce(tenYearsAfterLastPlacement, Always),
            ),
            HandledTable(
                name = "holiday_questionnaire_answer",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.HolidayQuestionnaireAnswer::class,
                expirationRule = Coalesce(tenYearsAfterLastPlacement, Always),
            ),
            HandledTable(
                name = "backup_pickup",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.BackupPickup::class,
                expirationRule = Coalesce(oneYearAfterLastPlacement, Always),
            ),
            HandledTable(
                name = "child_daily_note",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.ChildDailyNote::class,
                // In practice the scheduled job removeExpiredNotes deletes a note 14 hours after
                // its last change.
                expirationRule =
                    After(Period.ofDays(1), OwnColumn("modified_at", TIMESTAMP_WITH_TIME_ZONE)),
            ),
            HandledTable(
                name = "child_sticky_note",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.ChildStickyNote::class,
                expirationRule = Coalesce(oneYearAfterLastPlacement, Always),
            ),
            HandledTable(
                name = "nekku_special_diet_choices",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.NekkuSpecialDietChoice::class,
                expirationRule = Coalesce(oneYearAfterLastPlacement, Always),
            ),
            HandledTable(
                name = "calendar_event_time",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.CalendarEventTime::class,
                expirationRule = Coalesce(oneYearAfterLastPlacement, Always),
            ),
            HandledTable(
                name = "assistance_factor",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.AssistanceFactor::class,
                expirationRule =
                    Coalesce(
                        tenYearsAfterLastPlacement,
                        After(tenYears, OwnColumn("valid_during", FINITE_DATE_RANGE_END)),
                    ),
                financeFreeze =
                    if (valueDecisionCapacityFactorEnabled)
                        After(
                            FINANCE_FREEZE_WITH_MARGIN,
                            OwnColumn("valid_during", FINITE_DATE_RANGE_END),
                        )
                    else null,
            ),
            HandledTable(
                name = "daycare_assistance",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.DaycareAssistance::class,
                expirationRule =
                    Coalesce(
                        tenYearsAfterLastPlacement,
                        After(tenYears, OwnColumn("valid_during", FINITE_DATE_RANGE_END)),
                    ),
            ),
            HandledTable(
                name = "preschool_assistance",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.PreschoolAssistance::class,
                expirationRule =
                    Coalesce(
                        tenYearsAfterLastPlacement,
                        After(tenYears, OwnColumn("valid_during", FINITE_DATE_RANGE_END)),
                    ),
                safeForIntegrations = setOf(KOSKI),
            ),
            HandledTable(
                name = "other_assistance_measure",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.OtherAssistanceMeasure::class,
                expirationRule =
                    Coalesce(
                        tenYearsAfterLastPlacement,
                        After(tenYears, OwnColumn("valid_during", FINITE_DATE_RANGE_END)),
                    ),
                safeForIntegrations = setOf(KOSKI),
            ),
            HandledTable(
                name = "assistance_action",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.AssistanceAction::class,
                expirationRule =
                    Coalesce(tenYearsAfterLastPlacement, After(tenYears, OwnColumn("end_date"))),
            ),
            HandledTable(
                name = "assistance_action_option_ref",
                handledBy = CHILD,
                references =
                    listOf(primaryReference("action_id", referencedTable = "assistance_action")),
                identifiedByCols = listOf("action_id", "option_id"),
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "assistance_need_voucher_coefficient",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.AssistanceNeedVoucherCoefficient::class,
                expirationRule =
                    Coalesce(
                        tenYearsAfterLastPlacement,
                        After(tenYears, OwnColumn("validity_period", FINITE_DATE_RANGE_END)),
                    ),
                financeFreeze =
                    if (valueDecisionCapacityFactorEnabled) null
                    else
                        After(
                            FINANCE_FREEZE_WITH_MARGIN,
                            OwnColumn("validity_period", FINITE_DATE_RANGE_END),
                        ),
            ),
            HandledTable(
                name = "pedagogical_document",
                handledBy = CHILD,
                references = listOf(primaryReference("child_id", referencedTable = "child")),
                auditIdType = DatabaseTable.PedagogicalDocument::class,
                expirationRule =
                    Coalesce(
                        tenYearsAfterLastPlacement,
                        After(tenYears, OwnColumn("created_at", TIMESTAMP_WITH_TIME_ZONE)),
                    ),
            ),
            HandledTable(
                name = "pedagogical_document_read",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference(
                            "pedagogical_document_id",
                            referencedTable = "pedagogical_document",
                        ),
                        secondaryReference("person_id", referencedTable = "person"),
                    ),
                identifiedByCols = listOf("pedagogical_document_id", "person_id"),
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "service_application",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("child_id", referencedTable = "child"),
                        secondaryReference("person_id", referencedTable = "person"),
                    ),
                auditIdType = DatabaseTable.ServiceApplication::class,
                expirationRule =
                    AllOf(
                        After(fiveYears, OwnColumn("start_date")),
                        notWhileFinanceDecisionsFromServiceApplicationStart,
                    ),
            ),
            HandledTable(
                name = "fee_alteration",
                handledBy = CHILD,
                references = listOf(primaryReference("person_id", referencedTable = "child")),
                auditIdType = DatabaseTable.FeeAlteration::class,
                expirationRule =
                    AllOf(
                        Coalesce(
                            After(tenYears, OwnColumn("valid_to")),
                            After(tenYears, OwnColumn("valid_from")),
                        ),
                        Coalesce(tenYearsAfterLastPlacement, Always),
                    ),
                financeFreeze =
                    Coalesce(
                        After(FINANCE_FREEZE_WITH_MARGIN, OwnColumn("valid_to")),
                        After(FINANCE_FREEZE_WITH_MARGIN, lastPlacementEnd),
                        Always,
                    ),
            ),
            HandledTable(
                name = "voucher_value_decision",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("child_id", referencedTable = "child"),
                        secondaryReference("head_of_family_id", referencedTable = "person"),
                        secondaryReference("partner_id", referencedTable = "person"),
                    ),
                auditIdType = DatabaseTable.VoucherValueDecision::class,
                expirationRule =
                    AllOf(
                        voucherValueDecisionRetentionBeforeArchival,
                        notWhileVoucherValueDecisionAwaitingArchival,
                    ),
                financeFreeze = After(FINANCE_FREEZE_WITH_MARGIN, OwnColumn("valid_to")),
                safeForIntegrations = setOf(VARDA),
                asyncJobsPlannedOnDelete =
                    AsyncJobsOnDelete(listOf("document_key")) { row ->
                        listOfNotNull(row.valuesByColumn["document_key"]).map {
                            AsyncJob.DeleteVoucherValueDecisionPdf(it)
                        }
                    },
            ),
            HandledTable(
                name = "voucher_value_report_decision",
                handledBy = CHILD,
                references =
                    listOf(
                        primaryReference("decision_id", referencedTable = "voucher_value_decision"),
                    ),
                auditIdType = DatabaseTable.VoucherValueReportDecision::class,
                expirationRule = Always,
                // The report shows the months back to the finance freeze
                financeFreeze = After(FINANCE_FREEZE_WITH_MARGIN, voucherValueReportRowMonthEnd),
                deletedWithParent = true,
            ),
            HandledTable(
                name = "fridge_child",
                handledBy = ADULT,
                references =
                    listOf(
                        primaryReference("head_of_child", referencedTable = "person"),
                        secondaryReference("child_id", referencedTable = "child"),
                        optionalReference(
                            "created_by_application",
                            referencedTable = "application",
                            alsoNull = listOf("create_source"),
                        ),
                    ),
                independentRows = true,
                auditIdType = DatabaseTable.Parentship::class,
                expirationRule = Always,
                // Parentship expires once no finance decision it affects
                // can be regenerated: its own period or the placements of the children it affects
                // ended longer ago than the finance freeze, and none of them has a pending
                // application. The finance threads of the head wait for the same placements.
                financeFreeze =
                    AnyOf(
                        After(FINANCE_FREEZE_WITH_MARGIN, OwnColumn("end_date")),
                        AllOf(
                            Coalesce(
                                After(FINANCE_FREEZE_WITH_MARGIN, fridgeChildRelevantPlacementEnd),
                                Always,
                            ),
                            Coalesce(
                                After(
                                    FINANCE_THREAD_PLACEMENT_PERIOD,
                                    fridgeChildRelevantPlacementEnd,
                                ),
                                Always,
                            ),
                            notWhileFridgeChildRelevantApplicationPending,
                        ),
                    ),
            ),
            HandledTable(
                name = "fridge_partner",
                handledBy = ADULT,
                references =
                    listOf(
                        primaryReference("person_id", referencedTable = "person"),
                        optionalReference(
                            "created_from_application",
                            referencedTable = "application",
                            alsoNull = listOf("create_source"),
                        ),
                    ),
                identifiedByCols = listOf("partnership_id"),
                independentRows = true,
                auditIdType = DatabaseTable.Partnership::class,
                expirationRule = Always,
                // Partnership expires once no finance decision it affects
                // can be regenerated: its own period or the placements of the children it affects
                // ended longer ago than the finance freeze, and none of them has a pending
                // application. The finance threads of the partners wait for the same placements.
                financeFreeze =
                    AnyOf(
                        Coalesce(After(FINANCE_FREEZE_WITH_MARGIN, OwnColumn("end_date")), Never),
                        AllOf(
                            Coalesce(
                                After(
                                    FINANCE_FREEZE_WITH_MARGIN,
                                    fridgePartnerRelevantPlacementEnd,
                                ),
                                Always,
                            ),
                            Coalesce(
                                After(
                                    FINANCE_THREAD_PLACEMENT_PERIOD,
                                    fridgePartnerRelevantPlacementEnd,
                                ),
                                Always,
                            ),
                            notWhileFridgePartnerRelevantApplicationPending,
                        ),
                    ),
            ),
            HandledTable(
                name = "income",
                handledBy = ADULT,
                references =
                    listOf(
                        primaryReference("person_id", referencedTable = "person"),
                        optionalReference("application_id", referencedTable = "application"),
                    ),
                independentRows = true,
                auditIdType = DatabaseTable.Income::class,
                expirationRule =
                    Coalesce(
                        After(fiveYears, OwnColumn("valid_to")),
                        After(sixYears, OwnColumn("valid_from")),
                    ),
                financeFreeze =
                    Coalesce(
                        After(FINANCE_FREEZE_WITH_MARGIN, OwnColumn("valid_to")),
                        After(FINANCE_FREEZE_WITH_MARGIN, incomePersonLastFinanceDecisionEnd),
                        Always,
                    ),
            ),
            HandledTable(
                name = "income_statement",
                handledBy = ADULT,
                references = listOf(primaryReference("person_id", referencedTable = "person")),
                independentRows = true,
                auditIdType = DatabaseTable.IncomeStatement::class,
                expirationRule =
                    AllOf(
                        After(Period.ZERO, incomeStatementRetentionEnd),
                        notWhileIncomeStatementAwaitingHandling,
                    ),
            ),
            HandledTable(
                name = "fee_decision",
                handledBy = ADULT,
                references =
                    listOf(
                        primaryReference("head_of_family_id", referencedTable = "person"),
                        secondaryReference("partner_id", referencedTable = "person"),
                    ),
                auditIdType = DatabaseTable.FeeDecision::class,
                expirationRule =
                    AllOf(
                        feeDecisionRetentionBeforeArchival,
                        notWhileFeeDecisionAwaitingArchival,
                    ),
                financeFreeze =
                    After(
                        FINANCE_FREEZE_WITH_MARGIN,
                        OwnColumn("valid_during", FINITE_DATE_RANGE_END),
                    ),
                safeForIntegrations = setOf(VARDA),
                asyncJobsPlannedOnDelete =
                    AsyncJobsOnDelete(listOf("document_key")) { row ->
                        listOfNotNull(row.valuesByColumn["document_key"]).map {
                            AsyncJob.DeleteFeeDecisionPdf(it)
                        }
                    },
            ),
            HandledTable(
                name = "fee_decision_child",
                handledBy = ADULT,
                references =
                    listOf(
                        primaryReference("fee_decision_id", referencedTable = "fee_decision"),
                        secondaryReference("child_id", referencedTable = "child"),
                    ),
                auditIdType = DatabaseTable.FeeDecisionChild::class,
                expirationRule = Always,
                safeForIntegrations = setOf(VARDA),
                deletedWithParent = true,
            ),
            HandledTable(
                name = "finance_note",
                handledBy = ADULT,
                references = listOf(primaryReference("person_id", referencedTable = "person")),
                auditIdType = DatabaseTable.FinanceNote::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "income_notification",
                handledBy = ADULT,
                references = listOf(primaryReference("receiver_id", referencedTable = "person")),
                independentRows = true,
                auditIdType = DatabaseTable.IncomeNotification::class,
                expirationRule = After(tenYears, OwnColumn("created", TIMESTAMP_WITH_TIME_ZONE)),
            ),
            HandledTable(
                name = "daily_service_time_notification",
                handledBy = ADULT,
                references = listOf(primaryReference("guardian_id", referencedTable = "person")),
                independentRows = true,
                auditIdType = DatabaseTable.DailyServiceTimeNotification::class,
                expirationRule =
                    After(twoMonths, OwnColumn("created_at", TIMESTAMP_WITH_TIME_ZONE)),
            ),
            HandledTable(
                name = "invoice",
                handledBy = ADULT,
                references =
                    listOf(
                        primaryReference("head_of_family", referencedTable = "person"),
                        secondaryReference("codebtor", referencedTable = "person"),
                    ),
                auditIdType = DatabaseTable.Invoice::class,
                expirationRule = After(tenYears, invoiceChildrenPlacementOrPeriodEnd),
                financeFreeze = After(FINANCE_FREEZE_WITH_MARGIN, OwnColumn("period_end")),
            ),
            HandledTable(
                name = "invoice_row",
                handledBy = ADULT,
                references =
                    listOf(
                        primaryReference("invoice_id", referencedTable = "invoice"),
                        secondaryReference("child", referencedTable = "child"),
                        secondaryReference("correction_id", referencedTable = "invoice_correction"),
                    ),
                auditIdType = DatabaseTable.InvoiceRow::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            HandledTable(
                name = "invoice_correction",
                handledBy = ADULT,
                references =
                    listOf(
                        primaryReference("head_of_family_id", referencedTable = "person"),
                        secondaryReference("child_id", referencedTable = "child"),
                    ),
                auditIdType = DatabaseTable.InvoiceCorrection::class,
                expirationRule = After(tenYears, invoiceCorrectionChildPlacementOrPeriodEnd),
                financeFreeze =
                    After(FINANCE_FREEZE_WITH_MARGIN, OwnColumn("period", FINITE_DATE_RANGE_END)),
            ),
            HandledTable(
                name = "message_account",
                handledBy = ADULT,
                references = listOf(primaryReference("person_id", referencedTable = "person")),
                auditIdType = DatabaseTable.MessageAccount::class,
                expirationRule = Always,
                deletedWithParent = true,
            ),
            // The messages a citizen sent hold their account until the message removal deletes
            // the threads
            ExternalTable(
                name = "message",
                references =
                    listOf(secondaryReference("sender_id", referencedTable = "message_account")),
            ),
            ExternalTable(
                name = "message_content",
                references =
                    listOf(secondaryReference("author_id", referencedTable = "message_account")),
            ),
            ExternalTable(
                name = "message_thread",
                references =
                    listOf(optionalReference("application_id", referencedTable = "application")),
            ),
            // The message removal expires a thread by the placements of the children it records,
            // so the thread holds the child row and the placements deleted with it
            ExternalTable(
                name = "message_thread_children",
                references = listOf(secondaryReference("child_id", referencedTable = "child")),
            ),
        )
    val schema = SchemaDefinition(overrides.applyTo(tables))
    requireSafetyConditions(schema, valueDecisionCapacityFactorEnabled)
    return schema
}

private fun requireSafetyConditions(
    schema: SchemaDefinition,
    valueDecisionCapacityFactorEnabled: Boolean,
) {
    for (name in setOf("koski_study_right", "koski_upload_error", "varda_state")) {
        val table =
            requireNotNull(schema.tablesByName[name] as? HandledTable) {
                "$name holds the sync state of an integration, but it is not declared as a handled table"
            }
        require(table.deletedWithParent && schema.parentOf(table) == schema.child) {
            "$table holds the sync state of an integration, so it must be deleted with its parent ${schema.child}"
        }
    }
    val voucherValueReportRows =
        requireNotNull(schema.tablesByName["voucher_value_report_decision"] as? HandledTable) {
            "voucher_value_report_decision is not declared as a handled table"
        }
    require(
        voucherValueReportRows.deletedWithParent &&
            schema.parentOf(voucherValueReportRows)?.name == "voucher_value_decision" &&
            !voucherValueReportRows.independentRows,
    ) {
        "$voucherValueReportRows must be deleted with voucher_value_decision and be evaluated as a whole, so that the service voucher report loses all the rows of a child at once"
    }
    for (table in schema.handledTables) {
        // The sync state of each integration is deleted with the child row
        val readingIntegrations = buildSet {
            if (table.name in KOSKI_INPUT_TABLES || table == schema.child) add(KOSKI)
            if (table.name in VARDA_INPUT_TABLES || table == schema.child) add(VARDA)
        }
        require(table.safeForIntegrations == readingIntegrations) {
            "$table is safe for ${table.safeForIntegrations}, but it must be safe for exactly $readingIntegrations"
        }
        // Always on its own would delete the rows the first time a run reaches them
        require(
            table.expirationRule != Always ||
                table.deletedWithParent ||
                table.financeFreeze != null,
        ) {
            "$table: Always is the only rule, so the table must be deleted with its parent or wait for the finance freeze"
        }
    }
    fun HandledTable.waitsForFinanceFreezeDirectlyOrThroughParent(): Boolean =
        financeFreeze?.waitsForFinanceFreeze() == true ||
            (deletedWithParent &&
                schema.parentOf(this)?.waitsForFinanceFreezeDirectlyOrThroughParent() == true)
    for (name in financeInputTables(valueDecisionCapacityFactorEnabled)) {
        val table =
            requireNotNull(schema.tablesByName[name] as? HandledTable) {
                "The finance generators read $name, which is not declared as a handled table"
            }
        require(table.waitsForFinanceFreezeDirectlyOrThroughParent()) {
            "The finance generators read $table, so it must wait for the finance freeze, directly or through the parent it is deleted with"
        }
    }
    // The finance thread removal finds the children of a thread through these tables and waits for
    // their placements. A connection deleted earlier would let the thread expire before them.
    for (name in FINANCE_CONNECTION_TABLES) {
        val table =
            requireNotNull(schema.tablesByName[name] as? HandledTable) {
                "The finance thread removal reads $name, which is not declared as a handled table"
            }
        val root = schema.deletionBundleRoot(table)
        require(
            schema.handledTables.any {
                schema.deletionBundleRoot(it) == root && it.waitsForFinanceThreads()
            },
        ) {
            "The finance thread removal reads $table, so it must wait for the finance thread period after the placements of its children, directly or through a table it is deleted with"
        }
    }
}

/** Whether the finance freeze waits for the placements the finance thread removal waits for */
private fun HandledTable.waitsForFinanceThreads(): Boolean {
    val placementEnd =
        when (name) {
            "placement" -> OwnColumn("end_date")
            "fridge_child" -> fridgeChildRelevantPlacementEnd
            "fridge_partner" -> fridgePartnerRelevantPlacementEnd
            else -> return false
        }
    fun ExpirationRule.waits(): Boolean =
        when (this) {
            is After -> period == FINANCE_THREAD_PLACEMENT_PERIOD && dateSource == placementEnd
            is AllOf -> rules.any { it.waits() }
            // A parentship or a partnership that itself ended longer ago than the finance freeze
            // expires even if the children are still placed
            is AnyOf ->
                rules.all { it.waits() || it.usedDateSources() == setOf(OwnColumn("end_date")) }
            // Falls back only when there are no placements to wait for
            is Coalesce -> rules.first().waits()
            Always,
            Never,
            is ExpirationRule.NotWhile -> false
        }
    return financeFreeze?.waits() == true
}

private fun ExpirationRule.waitsForFinanceFreeze(): Boolean =
    when (this) {
        is After -> period == FINANCE_FREEZE_WITH_MARGIN
        is AllOf -> rules.any { it.waitsForFinanceFreeze() }
        is AnyOf -> rules.all { it.waitsForFinanceFreeze() }
        is Coalesce -> rules.any { it.waitsForFinanceFreeze() }
        Always,
        Never,
        is ExpirationRule.NotWhile -> false
    }
