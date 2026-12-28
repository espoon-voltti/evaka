// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.dataremoval

import evaka.core.PureJdbiTest
import evaka.core.absence.AbsenceCategory
import evaka.core.absence.application.AbsenceApplicationCreateRequest
import evaka.core.absence.application.insertAbsenceApplication
import evaka.core.application.ApplicationStatus
import evaka.core.application.ApplicationType
import evaka.core.application.persistence.club.Adult as ClubAdult
import evaka.core.application.persistence.club.Apply as ClubApply
import evaka.core.application.persistence.club.Child as ClubChild
import evaka.core.application.persistence.club.ClubFormV0
import evaka.core.application.persistence.daycare.Adult
import evaka.core.application.persistence.daycare.Apply
import evaka.core.application.persistence.daycare.Child as ApplicationFormChild
import evaka.core.application.persistence.daycare.DaycareFormV0
import evaka.core.assistance.OtherAssistanceMeasureType
import evaka.core.calendarevent.CalendarEventType
import evaka.core.childimages.insertChildImage
import evaka.core.decision.DecisionStatus
import evaka.core.decision.DecisionType
import evaka.core.document.ChildDocumentType
import evaka.core.document.DocumentDeletionBasis
import evaka.core.document.DocumentTemplateContent
import evaka.core.document.Question
import evaka.core.document.Section
import evaka.core.document.childdocument.AnsweredQuestion
import evaka.core.document.childdocument.ChildDocumentDecisionStatus
import evaka.core.document.childdocument.DocumentContent
import evaka.core.document.childdocument.DocumentStatus
import evaka.core.finance.notes.createFinanceNote
import evaka.core.holidayperiod.QuestionnaireType
import evaka.core.incomestatement.IncomeStatementBody
import evaka.core.incomestatement.IncomeStatementStatus
import evaka.core.insertServiceNeedOptions
import evaka.core.invoicing.domain.FeeAlterationType
import evaka.core.invoicing.domain.FeeDecisionStatus
import evaka.core.invoicing.domain.VoucherValueDecisionStatus
import evaka.core.invoicing.service.ProductKey
import evaka.core.messaging.createPersonMessageAccount
import evaka.core.nekku.insertNekkuSpecialDietChoice
import evaka.core.nekku.insertSpecialDiets
import evaka.core.note.child.sticky.ChildStickyNoteBody
import evaka.core.note.child.sticky.createChildStickyNote
import evaka.core.person.blockGuardian
import evaka.core.placement.PlacementSource
import evaka.core.reports.oldestShownVoucherValueReportMonth
import evaka.core.serviceneed.application.ServiceApplicationDecisionStatus
import evaka.core.shared.ApplicationId
import evaka.core.shared.AssistanceActionOptionId
import evaka.core.shared.BackupPickupId
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.ChildImageId
import evaka.core.shared.DatabaseTable
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.IncomeStatementId
import evaka.core.shared.PartnershipId
import evaka.core.shared.PedagogicalDocumentId
import evaka.core.shared.PersonId
import evaka.core.shared.PlacementId
import evaka.core.shared.VoucherValueDecisionId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.db.Database
import evaka.core.shared.dev.DevAbsence
import evaka.core.shared.dev.DevAssistanceAction
import evaka.core.shared.dev.DevAssistanceActionOption
import evaka.core.shared.dev.DevAssistanceFactor
import evaka.core.shared.dev.DevAssistanceNeedVoucherCoefficient
import evaka.core.shared.dev.DevBackupCare
import evaka.core.shared.dev.DevBackupPickup
import evaka.core.shared.dev.DevCalendarEvent
import evaka.core.shared.dev.DevCalendarEventTime
import evaka.core.shared.dev.DevCareArea
import evaka.core.shared.dev.DevChildAttendance
import evaka.core.shared.dev.DevChildDocument
import evaka.core.shared.dev.DevChildDocumentDecision
import evaka.core.shared.dev.DevChildDocumentPublishedVersion
import evaka.core.shared.dev.DevDailyServiceTimeNotification
import evaka.core.shared.dev.DevDailyServiceTimes
import evaka.core.shared.dev.DevDaycare
import evaka.core.shared.dev.DevDaycareAssistance
import evaka.core.shared.dev.DevDaycareGroup
import evaka.core.shared.dev.DevDaycareGroupPlacement
import evaka.core.shared.dev.DevDocumentTemplate
import evaka.core.shared.dev.DevEmployee
import evaka.core.shared.dev.DevFamilyContact
import evaka.core.shared.dev.DevFeeAlteration
import evaka.core.shared.dev.DevFeeDecision
import evaka.core.shared.dev.DevFeeDecisionChild
import evaka.core.shared.dev.DevFosterParent
import evaka.core.shared.dev.DevFridgeChild
import evaka.core.shared.dev.DevFridgePartnership
import evaka.core.shared.dev.DevGuardian
import evaka.core.shared.dev.DevHolidayQuestionnaire
import evaka.core.shared.dev.DevHolidayQuestionnaireAnswer
import evaka.core.shared.dev.DevIncome
import evaka.core.shared.dev.DevIncomeStatement
import evaka.core.shared.dev.DevInvoice
import evaka.core.shared.dev.DevInvoiceCorrection
import evaka.core.shared.dev.DevInvoiceRow
import evaka.core.shared.dev.DevOtherAssistanceMeasure
import evaka.core.shared.dev.DevPedagogicalDocument
import evaka.core.shared.dev.DevPerson
import evaka.core.shared.dev.DevPersonType
import evaka.core.shared.dev.DevPlacement
import evaka.core.shared.dev.DevPlacementDraft
import evaka.core.shared.dev.DevPlacementPlan
import evaka.core.shared.dev.DevPreschoolAssistance
import evaka.core.shared.dev.DevReservation
import evaka.core.shared.dev.DevServiceApplication
import evaka.core.shared.dev.DevServiceNeed
import evaka.core.shared.dev.DevVoucherValueDecision
import evaka.core.shared.dev.TestDecision
import evaka.core.shared.dev.insert
import evaka.core.shared.dev.insertTestApplication
import evaka.core.shared.dev.insertTestDecision
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.Translatable
import evaka.core.snDefaultDaycare
import evaka.instance.espoo.espooDataRetentionOverrides
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.BeforeEach

class DataRetentionQueriesIntegrationTest : PureJdbiTest(resetDbBeforeEach = true) {
    private val today = LocalDate.of(2026, 9, 12)
    private val now = HelsinkiDateTime.of(today, LocalTime.of(2, 0))
    private val longAgo = HelsinkiDateTime.of(LocalDate.of(2011, 1, 1), LocalTime.NOON)
    private val decisionArchivedAt = HelsinkiDateTime.of(LocalDate.of(2013, 1, 1), LocalTime.NOON)
    private val defaultSchema =
        buildDataRetentionSchema(
            valueDecisionCapacityFactorEnabled = false,
            overrides = DataRetentionOverrides.NONE,
        )

    private val area = DevCareArea()
    private val daycare = DevDaycare(areaId = area.id)
    private val group = DevDaycareGroup(daycareId = daycare.id)
    private val employee = DevEmployee()
    private val child = DevPerson(dateOfBirth = LocalDate.of(2011, 3, 4))
    private val guardian = DevPerson(dateOfBirth = LocalDate.of(1981, 5, 6))
    private val otherGuardian = DevPerson(dateOfBirth = LocalDate.of(1982, 7, 8))

    @BeforeEach
    fun setup() {
        db.transaction { tx ->
            tx.insert(area)
            tx.insert(daycare)
            tx.insert(group)
            tx.insert(employee)
            tx.insertServiceNeedOptions()
            tx.insert(child, DevPersonType.CHILD)
            tx.insert(guardian, DevPersonType.RAW_ROW)
            tx.insert(otherGuardian, DevPersonType.RAW_ROW)
            tx.setCreatedLongAgo(child.id, guardian.id, otherGuardian.id)
        }
    }

    /** Without the optimization, so that the graph holds everything the person has */
    private fun load(id: PersonId) = db.transaction {
        checkNotNull(it.loadPersonGraph(defaultSchema, id, today, optimized = false))
    }

    /** Asserts that the optimization does not change the plan */
    private fun Database.Transaction.optimizedPlan(
        id: PersonId,
        schema: SchemaDefinition,
    ): DeletionPlan {
        val unoptimizedPlan =
            checkNotNull(loadPersonGraph(schema, id, today, optimized = false)).evaluate(today)
        val optimizedPlan =
            checkNotNull(loadPersonGraph(schema, id, today, optimized = true)).evaluate(today)
        assertEquals(ComparablePlan(unoptimizedPlan), ComparablePlan(optimizedPlan))
        return optimizedPlan
    }

    private fun plan(id: PersonId, schema: SchemaDefinition = defaultSchema) = db.transaction {
        it.optimizedPlan(id, schema)
    }

    private fun execute(id: PersonId) = db.transaction { tx ->
        tx.executeDeletionPlan(tx.optimizedPlan(id, defaultSchema), now)
    }

    private data class ComparablePlan(
        val deletions: List<ComparableDeletion>,
        val childrenToFreezeForKoski: Set<ChildId>,
        val childrenToFreezeForVarda: Set<ChildId>,
        val asyncJobs: List<AsyncJob>,
    ) {
        constructor(
            plan: DeletionPlan,
        ) : this(
            deletions =
                plan.ownNodeDeletions.map {
                    ComparableDeletion(
                        nodeId = it.node.id,
                        rows = it.node.rows,
                        referenceClearings = it.referenceClearings,
                        orphanDeletions = it.orphanDeletions,
                    )
                },
            childrenToFreezeForKoski = plan.childrenToFreezeForKoski,
            childrenToFreezeForVarda = plan.childrenToFreezeForVarda,
            asyncJobs = plan.asyncJobs,
        )
    }

    private data class ComparableDeletion(
        val nodeId: OwnNodeId,
        val rows: List<OwnRow>,
        val referenceClearings: List<ReferenceClearing>,
        val orphanDeletions: List<OrphanDeletion>,
    )

    /** The loaded rows by table */
    private fun PersonGraph.rows(): Map<String, Int> =
        ownNodes.groupingBy { it.table.name }.fold(0) { count, node -> count + node.rows.size }

    private fun PersonGraph.foreign(): Set<String> =
        foreignNodes.map { "${it.table.name}.${it.referenceColumn}" }.toSet()

    private fun remaining(id: PersonId): Set<String> =
        load(id).ownNodes.filter { it.rows.isNotEmpty() }.map { it.table.name }.toSet()

    private fun count(sql: String): Int = db.read {
        it.createQuery { sql("SELECT count(*) FROM $sql") }.exactlyOne<Int>()
    }

    private fun personExists(id: PersonId) = count("person WHERE id = '${id.raw}'") == 1

    /** The Koski and Varda freeze timestamps of the child row */
    private fun freezes(id: PersonId): Map<String, HelsinkiDateTime?> = db.read { tx ->
        tx.createQuery {
                sql(
                    "SELECT koski_data_first_removed_at AS koski, varda_data_first_removed_at AS varda FROM child WHERE id = ${bind(id)}",
                )
            }
            .exactlyOne {
                mapOf(
                    "koski" to column<HelsinkiDateTime?>("koski"),
                    "varda" to column<HelsinkiDateTime?>("varda"),
                )
            }
    }

    private val noFreezes = mapOf<String, HelsinkiDateTime?>("koski" to null, "varda" to null)

    @Test
    fun `the child's graph holds the child's own rows, and the adults' rows that name the child as foreign rows`() {
        val family = db.transaction { it.insertFamily() }

        val graph = load(child.id)

        assertEquals(child.id, graph.targetPersonId)
        assertEquals(
            mapOf(
                "person" to 1,
                "child" to 1,
                "placement" to 2,
                "service_need" to 1,
                "daycare_group_placement" to 1,
                "backup_care" to 1,
                "application" to 1,
                "application_note" to 1,
                "application_other_guardian" to 1,
                "placement_plan" to 1,
                "placement_draft" to 1,
                "decision" to 1,
                "koski_study_right" to 1,
                "koski_upload_error" to 1,
                "varda_state" to 1,
                "child_images" to 1,
                "child_document" to 1,
                "child_document_read" to 1,
                "child_document_published_version" to 1,
                "guardian" to 2,
                "family_contact" to 1,
                "voucher_value_decision" to 1,
            ),
            graph.rows(),
        )
        assertEquals(setOf("fee_decision_child.child_id", "fridge_child.child_id"), graph.foreign())

        val placement = graph.ownNode(OwnNodeId.WholeTable("placement"))
        assertEquals(
            family.placementIds.map { it.raw }.toSet(),
            placement.rows.map { it.id.single() }.toSet(),
        )
        assertEquals(
            setOf(LocalDate.of(2013, 7, 31), family.lastPlacementEnd),
            placement.rows.map { it.dateByColumn.getValue("end_date") }.toSet(),
        )
        assertEquals(
            setOf(child.id.raw),
            placement.rows.map { it.idByBlockingReferenceColumn.getValue("child_id") }.toSet(),
        )

        val document =
            graph.ownNode(
                OwnNodeId.SingleRow(
                    "child_document",
                    RowIdentity(mapOf("id" to family.documentId.raw)),
                ),
            )
        assertEquals(
            family.lastPlacementEnd.plusDays(retentionDays.toLong()),
            document.rows.single().dateByCustomSource.getValue(childDocumentRetentionEnd),
        )
        assertEquals(
            true,
            document.rows
                .single()
                .mayExpireByNotWhileRule
                .getValue(notWhileChildDocumentAwaitingArchival),
        )

        val read =
            graph.ownNode(
                OwnNodeId.SingleRow(
                    "child_document_read",
                    RowIdentity(
                        mapOf(
                            "document_id" to family.documentId.raw,
                            "person_id" to guardian.id.raw,
                        ),
                    ),
                ),
            )
        assertEquals(
            guardian.id.raw,
            read.rows.single().idByBlockingReferenceColumn.getValue("person_id"),
        )

        val decision = graph.ownNode(OwnNodeId.WholeTable("decision"))
        assertEquals(
            mapOf(
                "document_key" to "decision.pdf",
                "other_guardian_document_key" to "decision-other-guardian.pdf",
            ),
            decision.rows.single().valueForJobByColumn,
        )
    }

    @Test
    fun `an adult's graph holds the adult's own rows, one node per row where the rows are independent, and the family's rows that name the adult as foreign rows`() {
        val family = db.transaction { it.insertFamily() }

        val graph = load(guardian.id)

        assertEquals(guardian.id, graph.targetPersonId)
        assertEquals(
            mapOf(
                "person" to 1,
                "child" to 0,
                "fridge_child" to 1,
                "fridge_partner" to 1,
                "income" to 2,
                "income_statement" to 1,
                "fee_decision" to 1,
                "fee_decision_child" to 1,
                "message_account" to 1,
            ),
            graph.rows(),
        )
        assertEquals(2, graph.ownNodes.count { it.table.name == "income" })
        assertEquals(
            OwnNodeId.SingleRow(
                "fridge_partner",
                RowIdentity(mapOf("partnership_id" to family.partnershipId.raw)),
            ),
            graph.ownNodes.single { it.table.name == "fridge_partner" }.id,
        )
        assertEquals(
            setOf(
                "application.guardian_id",
                "guardian.guardian_id",
                "child_document_read.person_id",
                "voucher_value_decision.head_of_family_id",
            ),
            graph.foreign(),
        )

        val other = load(otherGuardian.id)
        assertEquals(mapOf("person" to 1, "child" to 0, "fridge_partner" to 1), other.rows())
        assertEquals(
            setOf(
                "application_other_guardian.guardian_id",
                "fee_decision.partner_id",
                "guardian.guardian_id",
                "family_contact.contact_person_id",
                "voucher_value_decision.partner_id",
            ),
            other.foreign(),
        )
    }

    @Test
    fun `the child's run deletes what the child's rules govern, clears the optional references and leaves what the adults' rows still name`() {
        val family = db.transaction { it.insertFamily() }

        val result = execute(child.id)

        // The order of deletion is leaf-first; the database's foreign key checks enforce it here
        assertEquals(
            mapOf(
                "application_note" to 1,
                "application_other_guardian" to 1,
                "placement_plan" to 1,
                "placement_draft" to 1,
                "decision" to 1,
                "application" to 1,
                "child_images" to 1,
                "child_document_read" to 1,
                "child_document_published_version" to 1,
                "child_document" to 1,
                "family_contact" to 1,
                "voucher_value_decision" to 1,
            ),
            result.deletedRowCountsByTable,
        )
        assertEquals(
            mapOf(
                "placement" to 1,
                "fridge_child" to 1,
                "income" to 1,
                "fridge_partner" to 2,
                "message_thread" to 1,
            ),
            result.clearedRowCountsByTable,
        )
        // The identities of the deleted rows are returned for the audit log
        assertEquals(
            DeletedRows(
                DatabaseTable.Application::class,
                listOf(RowIdentity(mapOf("id" to family.applicationId.raw))),
            ),
            result.deletedRowsByTable["application"],
        )
        assertEquals(emptyList(), result.childrenFrozenForKoski)
        assertEquals(listOf(child.id), result.childrenFrozenForVarda)

        // The fee decision child and parentship rows of the adult's data hold the child row, and
        // with it the placements, backup placements and guardianships that must be deleted with it
        assertEquals(
            setOf(
                "person",
                "child",
                "placement",
                "service_need",
                "daycare_group_placement",
                "backup_care",
                "koski_study_right",
                "koski_upload_error",
                "varda_state",
                "guardian",
            ),
            remaining(child.id),
        )
        assertEquals(
            1,
            count(
                "placement WHERE id = '${family.placementIds.last().raw}' AND source IS NULL AND source_application_id IS NULL",
            ),
        )
        assertEquals(
            1,
            count(
                "income WHERE person_id = '${guardian.id.raw}' AND application_id IS NULL AND valid_to IS NOT NULL",
            ),
        )
        assertEquals(
            2,
            count(
                "fridge_partner WHERE partnership_id = '${family.partnershipId.raw}' AND created_from_application IS NULL AND create_source IS NULL",
            ),
        )
        assertEquals(
            1,
            count(
                "fridge_child WHERE child_id = '${child.id.raw}' AND created_by_application IS NULL AND create_source IS NULL",
            ),
        )
        assertEquals(1, count("message_thread WHERE application_id IS NULL"))
        assertEquals(mapOf("koski" to null, "varda" to now), freezes(child.id))
    }

    @Test
    fun `the plan queues the file deletions of the deleted rows`() {
        val family = db.transaction { it.insertFamily() }

        val plan = plan(child.id)

        assertEquals(
            setOf(
                AsyncJob.DeleteDecisionPdf("decision.pdf"),
                AsyncJob.DeleteDecisionPdf("decision-other-guardian.pdf"),
                AsyncJob.DeleteChildImage(family.imageId),
                AsyncJob.DeleteChildDocumentPdf("document.pdf"),
                AsyncJob.DeleteVoucherValueDecisionPdf("value-decision.pdf"),
            ),
            plan.asyncJobs.toSet(),
        )
        assertEquals(5, plan.asyncJobs.size)
    }

    @Test
    fun `an adult's run deletes the expired fee decision with its child rows, and the person row waits for the child's data, the adult's own rows and a recent login`() {
        val family = db.transaction { it.insertFamily() }
        // The same guardian's row for a sibling shares one column of the composite key
        val sibling = DevPerson(dateOfBirth = LocalDate.of(2013, 1, 1))
        db.transaction { tx ->
            tx.insert(sibling, DevPersonType.RAW_ROW)
            tx.insert(DevGuardian(guardianId = guardian.id, childId = sibling.id))
        }

        assertEquals(
            setOf(AsyncJob.DeleteFeeDecisionPdf("fee-decision.pdf")),
            plan(guardian.id).asyncJobs.toSet(),
        )
        val adult = execute(guardian.id)

        assertEquals(
            mapOf(
                "fee_decision_child" to 1,
                "fee_decision" to 1,
                "fridge_child" to 1,
                "income" to 1,
                "income_statement" to 1,
                "fridge_partner" to 2,
            ),
            adult.deletedRowCountsByTable,
        )
        assertEquals(emptyList(), adult.childrenFrozenForKoski)
        assertEquals(listOf(child.id), adult.childrenFrozenForVarda)
        // The partnership is deleted by its id, so the rows of both partners go
        assertEquals(
            0,
            count("fridge_partner WHERE partnership_id = '${family.partnershipId.raw}'"),
        )
        assertEquals(setOf("person", "income", "message_account"), remaining(guardian.id))

        val childRun = execute(child.id)

        assertEquals(
            mapOf(
                "application_note" to 1,
                "application_other_guardian" to 1,
                "placement_plan" to 1,
                "placement_draft" to 1,
                "decision" to 1,
                "application" to 1,
                "service_need" to 1,
                "daycare_group_placement" to 1,
                "placement" to 2,
                "backup_care" to 1,
                "koski_study_right" to 1,
                "koski_upload_error" to 1,
                "varda_state" to 1,
                "child_images" to 1,
                "child_document_read" to 1,
                "child_document_published_version" to 1,
                "child_document" to 1,
                "guardian" to 2,
                "family_contact" to 1,
                "voucher_value_decision" to 1,
                "child" to 1,
                "person" to 1,
            ),
            childRun.deletedRowCountsByTable,
        )
        // The child row goes with the plan, so there is nothing to freeze
        assertEquals(emptyList(), childRun.childrenFrozenForKoski)
        assertEquals(emptyList(), childRun.childrenFrozenForVarda)
        assertEquals(false, personExists(child.id))
        assertEquals(1, count("guardian WHERE child_id = '${sibling.id.raw}'"))

        // The sibling's guardianship holds the person row until the sibling's run deletes it
        assertEquals(emptyMap(), execute(guardian.id).deletedRowCountsByTable)
        assertEquals(1, execute(sibling.id).deletedRowCountsByTable["guardian"])

        // The income that has not expired holds the person row
        assertEquals(emptyMap(), execute(guardian.id).deletedRowCountsByTable)
        db.transaction {
            it.execute {
                sql(
                    "UPDATE income SET valid_from = '2013-01-01', valid_to = '2014-12-31' WHERE person_id = ${bind(guardian.id)}",
                )
            }
            it.execute {
                sql("UPDATE person SET last_login = ${bind(now)} WHERE id = ${bind(guardian.id)}")
            }
        }
        // A recent login keeps the person row on its own
        assertEquals(mapOf("income" to 1), execute(guardian.id).deletedRowCountsByTable)
        db.transaction {
            it.execute {
                sql("UPDATE person SET last_login = NULL WHERE id = ${bind(guardian.id)}")
            }
        }
        assertEquals(
            mapOf("message_account" to 1, "person" to 1),
            execute(guardian.id).deletedRowCountsByTable,
        )
        assertEquals(false, personExists(guardian.id))
    }

    @Test
    fun `the child's run deletes the support, absence, care and note rows after the last placement, and the foster parent and blocklist rows with the child row`() {
        // A child whose only placement ended long ago
        val period = FiniteDateRange(LocalDate.of(2014, 8, 1), LocalDate.of(2015, 6, 30))
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = period.start,
                    endDate = period.end,
                ),
            )
            // The head of family's parentship names the child, so it keeps the child row
            tx.insert(
                DevFridgeChild(
                    childId = child.id,
                    headOfChild = guardian.id,
                    startDate = child.dateOfBirth,
                    endDate = child.dateOfBirth.plusYears(18).minusDays(1),
                ),
            )
        }
        insertCareAndSupportRows(period)

        // The support, absence, care and note rows go, and the rows tied to the child row stay
        assertEquals(
            mapOf(
                "assistance_factor" to 1,
                "daycare_assistance" to 1,
                "preschool_assistance" to 1,
                "other_assistance_measure" to 1,
                "assistance_need_voucher_coefficient" to 1,
                "assistance_action_option_ref" to 1,
                "assistance_action" to 1,
                "pedagogical_document_read" to 1,
                "pedagogical_document" to 1,
                "absence_application" to 1,
                "absence" to 1,
                "daily_service_time" to 1,
                "holiday_questionnaire_answer" to 1,
                "backup_pickup" to 1,
                "child_daily_note" to 1,
                "child_sticky_note" to 1,
                "nekku_special_diet_choices" to 1,
                "calendar_event_time" to 1,
            ),
            execute(child.id).deletedRowCountsByTable,
        )
        assertEquals(
            setOf("person", "child", "placement", "foster_parent", "guardian_blocklist"),
            remaining(child.id),
        )

        // Once the parentship is gone, the child row goes and takes the foster parent and
        // blocklist rows with it
        db.transaction { tx ->
            tx.execute { sql("DELETE FROM fridge_child WHERE child_id = ${bind(child.id)}") }
        }
        assertEquals(
            mapOf(
                "placement" to 1,
                "foster_parent" to 1,
                "guardian_blocklist" to 1,
                "child" to 1,
                "person" to 1,
            ),
            execute(child.id).deletedRowCountsByTable,
        )
        assertEquals(false, personExists(child.id))
    }

    @Test
    fun `an adult's run deletes each expired income notification and daily service time notification on its own, and the finance notes with the person row`() {
        // A finance note, and one expired and one recent notification of each kind
        val recentDailyServiceTimeNotification = db.transaction { tx ->
            tx.createFinanceNote(
                guardian.id,
                "note",
                employee.user,
                longAgo,
            )
            tx.execute {
                sql(
                    """
INSERT INTO income_notification (receiver_id, notification_type, created)
VALUES
    (${bind(guardian.id)}, 'INITIAL_EMAIL', ${bind(longAgo)}),
    (${bind(guardian.id)}, 'REMINDER_EMAIL', ${bind(now.minusYears(1))})
""",
                )
            }
            tx.insert(
                DevDailyServiceTimeNotification(
                    guardianId = guardian.id,
                    createdAt = now.minusMonths(3),
                ),
            )
            tx.insert(
                DevDailyServiceTimeNotification(
                    guardianId = guardian.id,
                    createdAt = now.minusMonths(1),
                ),
            )
        }

        // The recent notifications keep the person row, and the finance note waits for it
        assertEquals(
            mapOf("income_notification" to 1, "daily_service_time_notification" to 1),
            execute(guardian.id).deletedRowCountsByTable,
        )
        assertEquals(
            setOf(
                "person",
                "finance_note",
                "income_notification",
                "daily_service_time_notification",
            ),
            remaining(guardian.id),
        )
        assertEquals(1, count("income_notification WHERE notification_type = 'REMINDER_EMAIL'"))
        assertEquals(
            1,
            count(
                "daily_service_time_notification WHERE id = '${recentDailyServiceTimeNotification.raw}'",
            ),
        )

        // Once every notification has expired, nothing keeps the person row
        db.transaction { tx ->
            tx.execute { sql("UPDATE income_notification SET created = ${bind(longAgo)}") }
            tx.execute {
                sql("UPDATE daily_service_time_notification SET created_at = ${bind(longAgo)}")
            }
        }
        assertEquals(
            mapOf(
                "income_notification" to 1,
                "daily_service_time_notification" to 1,
                "finance_note" to 1,
                "person" to 1,
            ),
            execute(guardian.id).deletedRowCountsByTable,
        )
        assertEquals(false, personExists(guardian.id))
    }

    @Test
    fun `the rows deleted are exactly the rows evaluated`() {
        db.transaction { it.insertFamily() }
        val plan = plan(guardian.id)
        val lateIncome = db.transaction { tx ->
            tx.insert(
                DevIncome(
                    personId = guardian.id,
                    validFrom = LocalDate.of(2010, 1, 1),
                    validTo = LocalDate.of(2010, 12, 31),
                    modifiedBy = employee.evakaUserId,
                ),
            )
        }

        val result = db.transaction { it.executeDeletionPlan(plan, now) }

        assertEquals(1, result.deletedRowCountsByTable["income"])
        assertEquals(1, count("income WHERE id = '${lateIncome.raw}'"))
    }

    @Test
    fun `a recent placement keeps everything the child's rules govern`() {
        db.transaction { it.insertFamily(lastPlacementEnd = today.minusDays(1)) }
        insertCareAndSupportRows(FiniteDateRange(today.minusYears(1), today.minusDays(1)))

        assertEquals(emptyMap(), execute(child.id).deletedRowCountsByTable)
        assertEquals(noFreezes, freezes(child.id))
    }

    @Test
    fun `after a recent placement, the optimization leaves out the tables known to stay and the foreign rows that could only block them`() {
        db.transaction { it.insertFamily(lastPlacementEnd = today.minusDays(1)) }

        val graph = db.transaction {
            checkNotNull(it.loadPersonGraph(defaultSchema, child.id, today, optimized = true))
        }
        assertEquals(
            mapOf(
                "person" to 1,
                "child" to 1,
                "placement" to 2,
                "child_document" to 1,
                "child_document_read" to 1,
                "child_document_published_version" to 1,
            ),
            graph.rows(),
        )
        assertEquals(emptySet(), graph.foreign())
        assertEquals(emptyList(), plan(child.id).ownNodeDeletions)
    }

    @Test
    fun `a child never placed expires through the fallbacks of the rules`() {
        val byStatus = db.transaction { tx ->
            tx.insertApplicationTree(ApplicationStatus.REJECTED, DecisionStatus.REJECTED)
            tx.insertChildImage(child.id)
            tx.insertDocument(tx.insert(devDocumentTemplate()), documentKey = "placement-end.pdf")
            val byStatus =
                tx.insertDocument(
                    tx.insert(
                        devDocumentTemplate(
                            basis = DocumentDeletionBasis.STATUS_TRANSITION,
                            retentionDays = 30,
                        ),
                    ),
                    documentKey = "status.pdf",
                )
            tx.insert(DevGuardian(guardianId = guardian.id, childId = child.id))
            tx.insert(
                DevFeeAlteration(
                    personId = child.id,
                    type = FeeAlterationType.DISCOUNT,
                    amount = 50.0,
                    isAbsolute = false,
                    validFrom = LocalDate.of(2014, 1, 1),
                    validTo = null,
                    modifiedBy = employee.evakaUserId,
                ),
            )
            tx.insert(
                DevFamilyContact(
                    id = UUID.randomUUID(),
                    childId = child.id,
                    contactPersonId = otherGuardian.id,
                    priority = 1,
                ),
            )
            byStatus
        }

        val graph = load(child.id)
        assert(graph.ownNodes.none { it.table.name == "placement" })
        val document =
            graph.ownNode(
                OwnNodeId.SingleRow("child_document", RowIdentity(mapOf("id" to byStatus.raw))),
            )
        assertEquals(
            longAgo.toLocalDate().plusDays(30),
            document.rows.single().dateByCustomSource.getValue(childDocumentRetentionEnd),
        )

        val result = execute(child.id)

        // The application and its decision expire ten years after they were sent, and the documents
        // ten years after their last status change or the template's days after it. The open-ended
        // fee alteration expires ten years after it started, and the family contact at once. The
        // image waits a year after its update and the guardianship for the child row.
        assertEquals(
            mapOf(
                "application_note" to 1,
                "application_other_guardian" to 1,
                "placement_plan" to 1,
                "placement_draft" to 1,
                "decision" to 1,
                "application" to 1,
                "child_document_read" to 2,
                "child_document_published_version" to 2,
                "child_document" to 2,
                "fee_alteration" to 1,
                "family_contact" to 1,
            ),
            result.deletedRowCountsByTable,
        )
        assertEquals(
            setOf("person", "child", "child_images", "guardian"),
            remaining(child.id),
        )
        // The application was read by Varda, but the child was never sent there
        assertEquals(emptyList(), result.childrenFrozenForVarda)
        assertEquals(noFreezes, freezes(child.id))
    }

    @Test
    fun `a person without a child row is deleted once the parentship that names them as a child is gone`() {
        val sibling = DevPerson(dateOfBirth = LocalDate.of(2013, 1, 1))
        db.transaction { tx ->
            tx.insert(sibling, DevPersonType.RAW_ROW)
            tx.setCreatedLongAgo(sibling.id)
            tx.insert(
                DevFridgeChild(
                    childId = sibling.id,
                    headOfChild = guardian.id,
                    startDate = sibling.dateOfBirth,
                    endDate = LocalDate.of(2015, 12, 31),
                ),
            )
        }
        val graph = load(sibling.id)
        assertEquals(mapOf("person" to 1, "child" to 0), graph.rows())
        assertEquals(setOf("fridge_child.child_id"), graph.foreign())

        // The parentship is the guardian's row, and it holds the sibling's person row
        assertEquals(emptyMap(), execute(sibling.id).deletedRowCountsByTable)
        // It ended long enough ago for the finance freeze, and the guardian has nothing else
        assertEquals(
            mapOf("fridge_child" to 1, "person" to 1),
            execute(guardian.id).deletedRowCountsByTable,
        )

        val result = execute(sibling.id)

        assertEquals(mapOf("person" to 1), result.deletedRowCountsByTable)
        assertEquals(emptyList(), result.childrenFrozenForKoski)
        assertEquals(emptyList(), result.childrenFrozenForVarda)
        assertEquals(false, personExists(sibling.id))
    }

    @Test
    fun `an ongoing parentship waits for the placements of the partner's children during the partnership`() {
        // The parentship lasts until the child turns 18, but the child's placement ended long
        // enough ago for the finance freeze
        val stepchild = DevPerson(dateOfBirth = LocalDate.of(2018, 1, 1))
        val partnershipId = db.transaction { tx ->
            tx.insert(stepchild, DevPersonType.CHILD)
            tx.insert(
                DevFridgeChild(
                    childId = child.id,
                    headOfChild = guardian.id,
                    startDate = child.dateOfBirth,
                    endDate = child.dateOfBirth.plusYears(18).minusDays(1),
                ),
            )
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2012, 8, 1),
                    endDate = LocalDate.of(2018, 5, 31),
                ),
            )
            tx.insert(
                DevFridgeChild(
                    childId = stepchild.id,
                    headOfChild = otherGuardian.id,
                    startDate = stepchild.dateOfBirth,
                    endDate = stepchild.dateOfBirth.plusYears(18).minusDays(1),
                ),
            )
            tx.insert(
                DevPlacement(
                    childId = stepchild.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2019, 8, 1),
                    endDate = LocalDate.of(2025, 5, 31),
                ),
            )
            tx.insert(
                DevFridgePartnership(
                    first = guardian.id,
                    second = otherGuardian.id,
                    startDate = LocalDate.of(2019, 1, 1),
                    createdAt = longAgo,
                ),
            )
        }

        // The partner's child was placed until 2025 while the partnership and both parentships
        // overlapped
        assertEquals(null, execute(guardian.id).deletedRowCountsByTable["fridge_child"])

        // A partnership that ended before the parentship began makes the partner's child
        // irrelevant
        db.transaction {
            it.execute {
                sql(
                    "UPDATE fridge_partner SET start_date = '2009-01-01', end_date = '2010-12-31' WHERE partnership_id = ${bind(partnershipId)}",
                )
            }
        }
        assertEquals(1, execute(guardian.id).deletedRowCountsByTable["fridge_child"])
    }

    @Test
    fun `each parentship is evaluated on its own, so an ended one does not wait for the head's ongoing ones`() {
        val youngChild = DevPerson(dateOfBirth = LocalDate.of(2020, 1, 1))
        db.transaction { tx ->
            tx.insert(youngChild, DevPersonType.CHILD)
            tx.insert(
                DevFridgeChild(
                    childId = child.id,
                    headOfChild = guardian.id,
                    startDate = child.dateOfBirth,
                    endDate = LocalDate.of(2015, 12, 31),
                ),
            )
            tx.insert(
                DevFridgeChild(
                    childId = youngChild.id,
                    headOfChild = guardian.id,
                    startDate = youngChild.dateOfBirth,
                    endDate = youngChild.dateOfBirth.plusYears(18).minusDays(1),
                ),
            )
            tx.insert(
                DevPlacement(
                    childId = youngChild.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2021, 8, 1),
                    endDate = LocalDate.of(2027, 5, 31),
                ),
            )
        }

        // The child's parentship ended long enough ago for the finance freeze, while the young
        // child is still placed
        assertEquals(mapOf("fridge_child" to 1), execute(guardian.id).deletedRowCountsByTable)
        assertEquals(1, count("fridge_child WHERE child_id = '${youngChild.id.raw}'"))
    }

    @Test
    fun `an open-ended partnership waits for a pending application of the partner's child, and for the child's placements until they ended long enough ago`() {
        val applicationId = db.transaction { tx ->
            tx.insert(
                DevFridgePartnership(
                    first = guardian.id,
                    second = otherGuardian.id,
                    startDate = LocalDate.of(2012, 1, 1),
                    createdAt = longAgo,
                ),
            )
            tx.insert(
                DevFridgeChild(
                    childId = child.id,
                    headOfChild = otherGuardian.id,
                    startDate = child.dateOfBirth,
                    endDate = child.dateOfBirth.plusYears(18).minusDays(1),
                ),
            )
            tx.insertApplication(
                child.id,
                ApplicationStatus.SENT,
                sentDate = today.minusMonths(1),
            )
        }

        assertEquals(null, execute(guardian.id).deletedRowCountsByTable["fridge_partner"])

        db.transaction { tx ->
            tx.execute {
                sql("UPDATE application SET status = 'ACTIVE' WHERE id = ${bind(applicationId)}")
            }
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2021, 8, 1),
                    endDate = LocalDate.of(2025, 5, 31),
                ),
            )
        }

        assertEquals(null, execute(guardian.id).deletedRowCountsByTable["fridge_partner"])

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE placement SET start_date = '2012-08-01', end_date = '2018-05-31' WHERE child_id = ${bind(child.id)}",
                )
            }
        }

        assertEquals(2, execute(guardian.id).deletedRowCountsByTable["fridge_partner"])
    }

    @Test
    fun `a partnership without children expires at once`() {
        db.transaction { tx ->
            tx.insert(
                DevFridgePartnership(
                    first = guardian.id,
                    second = otherGuardian.id,
                    startDate = LocalDate.of(2012, 1, 1),
                    createdAt = now,
                ),
            )
        }

        assertEquals(2, execute(guardian.id).deletedRowCountsByTable["fridge_partner"])
    }

    @Test
    fun `an ongoing parentship of a family with no placements and no pending applications expires at once`() {
        db.transaction { tx ->
            tx.insert(
                DevFridgeChild(
                    childId = child.id,
                    headOfChild = guardian.id,
                    startDate = child.dateOfBirth,
                    endDate = child.dateOfBirth.plusYears(18).minusDays(1),
                ),
            )
        }

        assertEquals(1, execute(guardian.id).deletedRowCountsByTable["fridge_child"])
    }

    @Test
    fun `a pending application holds the parentships and the partnership of a family whose other placements ended long ago, until it is cancelled`() {
        val baby = DevPerson(dateOfBirth = LocalDate.of(2025, 3, 1))
        val applicationId = db.transaction { tx ->
            tx.insert(baby, DevPersonType.CHILD)
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2012, 8, 1),
                    endDate = LocalDate.of(2018, 5, 31),
                ),
            )
            tx.insert(
                DevFridgeChild(
                    childId = child.id,
                    headOfChild = guardian.id,
                    startDate = child.dateOfBirth,
                    endDate = child.dateOfBirth.plusYears(18).minusDays(1),
                ),
            )
            tx.insert(
                DevFridgeChild(
                    childId = baby.id,
                    headOfChild = guardian.id,
                    startDate = today.minusMonths(1),
                    endDate = baby.dateOfBirth.plusYears(18).minusDays(1),
                ),
            )
            tx.insert(
                DevFridgePartnership(
                    first = guardian.id,
                    second = otherGuardian.id,
                    startDate = today.minusMonths(1),
                    createdAt = now,
                ),
            )
            tx.insertApplication(
                baby.id,
                ApplicationStatus.WAITING_PLACEMENT,
                sentDate = today.minusMonths(2),
            )
        }

        val held = execute(guardian.id).deletedRowCountsByTable
        assertEquals(null, held["fridge_child"])
        assertEquals(null, held["fridge_partner"])

        db.transaction { tx ->
            tx.execute {
                sql("UPDATE application SET status = 'CANCELLED' WHERE id = ${bind(applicationId)}")
            }
        }

        val deleted = execute(guardian.id).deletedRowCountsByTable
        assertEquals(2, deleted["fridge_child"])
        assertEquals(2, deleted["fridge_partner"])
    }

    @Test
    fun `a pending application is kept a year after it was sent, even when the last placement ended long ago`() {
        val applicationId = db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2012, 8, 1),
                    endDate = LocalDate.of(2014, 7, 31),
                ),
            )
            tx.insertApplication(
                child.id,
                ApplicationStatus.WAITING_PLACEMENT,
                sentDate = today.minusYears(1),
            )
        }

        assertEquals(null, execute(child.id).deletedRowCountsByTable["application"])

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE application SET sentdate = ${bind(today.minusYears(1).minusDays(1))} WHERE id = ${bind(applicationId)}",
                )
            }
        }

        assertEquals(1, execute(child.id).deletedRowCountsByTable["application"])
    }

    @Test
    fun `a pending decision keeps its application a year after the decision was sent, even when the last placement ended long ago`() {
        val applicationId = db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2012, 8, 1),
                    endDate = LocalDate.of(2014, 7, 31),
                ),
            )
            tx.insertApplicationTree(ApplicationStatus.WAITING_CONFIRMATION, DecisionStatus.PENDING)
        }
        fun setDecisionSent(date: LocalDate) = db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE decision SET sent_date = ${bind(date)} WHERE application_id = ${bind(applicationId)}",
                )
            }
        }

        setDecisionSent(today.minusYears(1))
        assertEquals(null, execute(child.id).deletedRowCountsByTable["application"])

        setDecisionSent(today.minusYears(1).minusDays(1))
        val deleted = execute(child.id).deletedRowCountsByTable
        assertEquals(1, deleted["application"])
        assertEquals(1, deleted["decision"])
    }

    @Test
    fun `a pending application of a child never placed expires ten years after it was sent`() {
        val applicationId = db.transaction { tx ->
            tx.insertApplication(
                child.id,
                ApplicationStatus.SENT,
                sentDate = today.minusYears(10),
            )
        }

        assertEquals(null, execute(child.id).deletedRowCountsByTable["application"])

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE application SET sentdate = ${bind(today.minusYears(10).minusDays(1))} WHERE id = ${bind(applicationId)}",
                )
            }
        }

        assertEquals(1, execute(child.id).deletedRowCountsByTable["application"])
    }

    @Test
    fun `a draft of a child never placed expires 60 days after it was created, and does not shorten the retention of a sent application`() {
        val (draftId, sentId) =
            db.transaction { tx ->
                tx.insertApplication(child.id, ApplicationStatus.CREATED, sentDate = null) to
                    tx.insertApplication(
                        child.id,
                        ApplicationStatus.CANCELLED,
                        sentDate = today.minusYears(1),
                    )
            }
        fun setDraftCreated(date: LocalDate) = db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE application SET created_at = ${bind(HelsinkiDateTime.of(date, LocalTime.NOON))} WHERE id = ${bind(draftId)}",
                )
            }
        }

        setDraftCreated(today.minusDays(61))
        assertEquals(null, execute(child.id).deletedRowCountsByTable["application"])

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE application SET sentdate = ${bind(today.minusYears(10).minusDays(1))} WHERE id = ${bind(sentId)}",
                )
            }
        }
        setDraftCreated(today.minusDays(60))
        assertEquals(null, execute(child.id).deletedRowCountsByTable["application"])

        setDraftCreated(today.minusDays(61))
        assertEquals(2, execute(child.id).deletedRowCountsByTable["application"])
    }

    @Test
    fun `a resolved application of a child never placed expires ten years after it was sent`() {
        val applicationId = db.transaction { tx ->
            tx.insertApplication(
                child.id,
                ApplicationStatus.CANCELLED,
                sentDate = today.minusYears(10),
            )
        }

        assertEquals(null, execute(child.id).deletedRowCountsByTable["application"])

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE application SET sentdate = ${bind(today.minusYears(10).minusDays(1))} WHERE id = ${bind(applicationId)}",
                )
            }
        }

        assertEquals(1, execute(child.id).deletedRowCountsByTable["application"])
    }

    @Test
    fun `a resolved application sent after the last placement ended expires with the placement, ten years after it ended`() {
        db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = today.minusYears(12),
                    endDate = today.minusYears(10),
                ),
            )
            tx.insertApplication(
                child.id,
                ApplicationStatus.CANCELLED,
                sentDate = today.minusYears(1),
            )
        }

        assertEquals(null, execute(child.id).deletedRowCountsByTable["application"])

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE placement SET end_date = end_date - 1 WHERE child_id = ${bind(child.id)}",
                )
            }
        }

        assertEquals(1, execute(child.id).deletedRowCountsByTable["application"])
    }

    @Test
    fun `an application waits for its decision, which expires ten years after it was sent`() {
        val applicationId = db.transaction { tx ->
            tx.insertApplicationTree(ApplicationStatus.REJECTED, DecisionStatus.REJECTED)
        }
        fun setDecisionSent(date: LocalDate) = db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE decision SET sent_date = ${bind(date)} WHERE application_id = ${bind(applicationId)}",
                )
            }
        }

        setDecisionSent(today.minusYears(10))
        assertEquals(null, execute(child.id).deletedRowCountsByTable["application"])

        setDecisionSent(today.minusYears(10).minusDays(1))
        val deleted = execute(child.id).deletedRowCountsByTable
        assertEquals(1, deleted["application"])
        assertEquals(1, deleted["decision"])
    }

    @Test
    fun `an accepted or rejected decision keeps its application until it has been archived, unless it is a club decision`() {
        val applicationId = db.transaction { tx ->
            tx.insertApplicationTree(
                ApplicationStatus.REJECTED,
                DecisionStatus.REJECTED,
                decisionArchived = false,
            )
        }
        db.transaction { tx ->
            val clubApplicationId =
                tx.insertTestApplication(
                    type = ApplicationType.CLUB,
                    sentDate = LocalDate.of(2012, 4, 1),
                    status = ApplicationStatus.REJECTED,
                    confidential = false,
                    guardianId = guardian.id,
                    childId = child.id,
                    document =
                        ClubFormV0(
                            child = ClubChild(dateOfBirth = null),
                            guardian = ClubAdult(),
                            apply = ClubApply(preferredUnits = listOf(daycare.id)),
                        ),
                    modifiedAt = longAgo,
                )
            tx.insertTestDecision(
                TestDecision(
                    createdBy = employee.evakaUserId,
                    sentDate = LocalDate.of(2012, 6, 1),
                    unitId = daycare.id,
                    applicationId = clubApplicationId,
                    type = DecisionType.CLUB,
                    startDate = LocalDate.of(2012, 8, 1),
                    endDate = LocalDate.of(2013, 5, 31),
                    status = DecisionStatus.REJECTED,
                ),
            )
        }

        assertEquals(null, plan(child.id).rowCountsByTable()["application"])

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE decision SET archived_at = ${bind(now)} WHERE application_id = ${bind(applicationId)}",
                )
            }
        }

        assertEquals(2, plan(child.id).rowCountsByTable()["application"])
    }

    /** The rows of the decision tables that the plans of the child and of the guardian delete */
    private fun deletedDecisions(schema: SchemaDefinition = defaultSchema): Map<String, Int?> {
        val childPlan = plan(child.id, schema).rowCountsByTable()
        val guardianPlan = plan(guardian.id, schema).rowCountsByTable()
        return mapOf(
            "decision" to childPlan["decision"],
            "voucher_value_decision" to childPlan["voucher_value_decision"],
            "fee_decision" to guardianPlan["fee_decision"],
        )
    }

    private fun setFinanceDecisionStatuses(
        feeDecisionStatus: FeeDecisionStatus,
        voucherValueDecisionStatus: VoucherValueDecisionStatus,
    ) = db.transaction { tx ->
        tx.execute { sql("UPDATE fee_decision SET status = ${bind(feeDecisionStatus)}") }
        tx.execute {
            sql("UPDATE voucher_value_decision SET status = ${bind(voucherValueDecisionStatus)}")
        }
    }

    @Test
    fun `a sent or annulled fee or voucher value decision waits until it has been archived`() {
        db.transaction { it.insertFamily() }
        val allDeleted = mapOf("decision" to 1, "voucher_value_decision" to 1, "fee_decision" to 1)
        val financeDecisionsKept =
            mapOf("decision" to 1, "voucher_value_decision" to null, "fee_decision" to null)
        assertEquals(allDeleted, deletedDecisions())

        setFinanceDecisionStatuses(FeeDecisionStatus.SENT, VoucherValueDecisionStatus.SENT)
        assertEquals(financeDecisionsKept, deletedDecisions())

        setFinanceDecisionStatuses(FeeDecisionStatus.ANNULLED, VoucherValueDecisionStatus.ANNULLED)
        assertEquals(financeDecisionsKept, deletedDecisions())

        setFinanceDecisionStatuses(
            FeeDecisionStatus.WAITING_FOR_MANUAL_SENDING,
            VoucherValueDecisionStatus.WAITING_FOR_MANUAL_SENDING,
        )
        assertEquals(allDeleted, deletedDecisions())

        setFinanceDecisionStatuses(FeeDecisionStatus.SENT, VoucherValueDecisionStatus.SENT)
        db.transaction { tx ->
            tx.execute { sql("UPDATE fee_decision SET archived_at = ${bind(now)}") }
            tx.execute { sql("UPDATE voucher_value_decision SET archived_at = ${bind(now)}") }
        }
        assertEquals(allDeleted, deletedDecisions())
    }

    @Test
    fun `with the overrides of Espoo, which archives only child documents, the decisions do not wait for archival`() {
        db.transaction { tx ->
            tx.insertFamily()
            tx.execute { sql("UPDATE decision SET archived_at = NULL") }
        }
        setFinanceDecisionStatuses(FeeDecisionStatus.SENT, VoucherValueDecisionStatus.SENT)
        val espooSchema =
            buildDataRetentionSchema(
                valueDecisionCapacityFactorEnabled = false,
                overrides = espooDataRetentionOverrides,
            )

        assertEquals(
            mapOf("decision" to null, "voucher_value_decision" to null, "fee_decision" to null),
            deletedDecisions(),
        )
        assertEquals(
            mapOf("decision" to 1, "voucher_value_decision" to 1, "fee_decision" to 1),
            deletedDecisions(espooSchema),
        )
    }

    @Test
    fun `a deleted decision document takes its decision row with it, and a kept one keeps its decision`() {
        db.transaction { it.insertFamily() }
        val expiredDecision = acceptedDecision()
        val keptDecision = acceptedDecision()
        db.transaction { tx ->
            tx.insertDocument(
                tx.insert(devDocumentTemplate(type = ChildDocumentType.OTHER_DECISION)),
                documentKey = "expired-decision.pdf",
                decision = expiredDecision,
            )
            val keptTemplateId =
                tx.insert(
                    devDocumentTemplate(
                        type = ChildDocumentType.OTHER_DECISION,
                        basis = DocumentDeletionBasis.STATUS_TRANSITION,
                        retentionDays = 100 * 365,
                    ),
                )
            tx.insertDocument(
                keptTemplateId,
                documentKey = "kept-decision.pdf",
                decision = keptDecision,
            )
        }

        val result = execute(child.id)

        // The family's document and the expired decision document
        assertEquals(2, result.deletedRowCountsByTable["child_document"])
        assertEquals(1, result.deletedRowCountsByTable["child_document_decision"])
        val order = result.deletedRowCountsByTable.keys.toList()
        assertEquals(order.indexOf("child_document") + 1, order.indexOf("child_document_decision"))
        assertEquals(0, count("child_document_decision WHERE id = '${expiredDecision.id.raw}'"))
        assertEquals(1, count("child_document_decision WHERE id = '${keptDecision.id.raw}'"))
    }

    @Test
    fun `a document that must be archived holds its rows until it has been archived`() {
        val family = db.transaction { it.insertFamily() }
        val archivedDocumentId = db.transaction { tx ->
            val templateId = tx.insert(devDocumentTemplate(archiveExternally = true))
            tx.insertDocument(templateId, documentKey = "archived.pdf")
        }

        val first = execute(child.id)

        assertEquals(1, first.deletedRowCountsByTable["child_document"])
        assertEquals(1, first.deletedRowCountsByTable["child_document_read"])
        assertEquals(1, first.deletedRowCountsByTable["child_document_published_version"])
        assertEquals(0, count("child_document WHERE id = '${family.documentId.raw}'"))
        assertEquals(1, count("child_document WHERE id = '${archivedDocumentId.raw}'"))

        db.transaction {
            it.execute {
                sql(
                    "UPDATE child_document SET archived_at = ${bind(now)} WHERE id = ${bind(archivedDocumentId)}",
                )
            }
        }
        val second = execute(child.id)

        assertEquals(
            mapOf(
                "child_document_read" to 1,
                "child_document_published_version" to 1,
                "child_document" to 1,
            ),
            second.deletedRowCountsByTable,
        )
    }

    @Test
    fun `the report rows of a voucher value decision keep it while the report shows the month that holds them, and are deleted with it`() {
        val family = db.transaction { it.insertFamily() }
        // A correction to the decision, frozen years after it ended
        val oldestShownMonth = oldestShownVoucherValueReportMonth(today)
        db.transaction { tx ->
            tx.execute {
                sql(
                    """
WITH snapshot AS (
    INSERT INTO voucher_value_report_snapshot (month, year, taken_at)
    VALUES (${bind(oldestShownMonth.monthValue)}, ${bind(oldestShownMonth.year)}, ${bind(now)})
    RETURNING id
)
INSERT INTO voucher_value_report_decision (voucher_value_report_snapshot_id, decision_id, realized_amount, realized_period, type)
SELECT id, ${bind(family.voucherValueDecisionId)}, 100, daterange('2015-06-01', '2015-07-01'), 'CORRECTION'
FROM snapshot
""",
                )
            }
        }

        assertEquals(null, execute(child.id).deletedRowCountsByTable["voucher_value_decision"])

        val monthNoLongerShown = oldestShownMonth.minusMonths(2)
        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE voucher_value_report_snapshot SET year = ${bind(monthNoLongerShown.year)}, month = ${bind(monthNoLongerShown.monthValue)}",
                )
            }
        }
        val result = execute(child.id)

        assertEquals(1, result.deletedRowCountsByTable["voucher_value_decision"])
        assertEquals(1, result.deletedRowCountsByTable["voucher_value_report_decision"])
        assertEquals(1, count("voucher_value_report_snapshot"))
    }

    @Test
    fun `a fee decision waits for the placements of the children on it`() {
        db.transaction { it.insertFamily() }
        val latePlacement = db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2019, 8, 1),
                    endDate = LocalDate.of(2020, 6, 30),
                ),
            )
        }

        val kept = execute(guardian.id).deletedRowCountsByTable
        assertEquals(null, kept["fee_decision"])
        assertEquals(null, kept["fee_decision_child"])

        db.transaction { tx ->
            tx.execute { sql("DELETE FROM placement WHERE id = ${bind(latePlacement)}") }
        }

        assertEquals(
            mapOf("fee_decision_child" to 1, "fee_decision" to 1),
            execute(guardian.id).deletedRowCountsByTable,
        )
    }

    @Test
    fun `a head of family's fee decision, invoice and correction count from their children's placements, or from their own end when the children have none`() {
        val sibling = DevPerson(dateOfBirth = LocalDate.of(2012, 2, 3))
        val placementId = db.transaction { tx ->
            tx.insert(sibling, DevPersonType.CHILD)
            fun feeDecision(validDuring: FiniteDateRange, childId: ChildId) {
                val feeDecisionId =
                    tx.insert(
                        DevFeeDecision(validDuring = validDuring, headOfFamilyId = guardian.id),
                    )
                tx.insert(
                    DevFeeDecisionChild(
                        feeDecisionId = feeDecisionId,
                        childId = childId,
                        placementUnitId = daycare.id,
                    ),
                )
            }
            fun invoice(month: YearMonth, childId: ChildId) =
                tx.insert(
                    DevInvoice(
                        periodStart = month.atDay(1),
                        periodEnd = month.atEndOfMonth(),
                        headOfFamilyId = guardian.id,
                        areaId = area.id,
                        rows = listOf(DevInvoiceRow(childId = childId, unitId = daycare.id)),
                    ),
                )
            fun correction(month: YearMonth, childId: ChildId) =
                tx.insert(
                    DevInvoiceCorrection(
                        targetMonth = null,
                        headOfFamilyId = guardian.id,
                        childId = childId,
                        unitId = daycare.id,
                        product = ProductKey("DAYCARE"),
                        period = FiniteDateRange(month.atDay(1), month.atEndOfMonth()),
                        amount = 1,
                        unitPrice = 100,
                        description = "",
                        note = "",
                    ),
                )
            // The sibling was never placed, so these count from their own end in 2015
            feeDecision(
                FiniteDateRange(LocalDate.of(2015, 1, 1), LocalDate.of(2015, 12, 31)),
                sibling.id,
            )
            invoice(YearMonth.of(2015, 12), sibling.id)
            correction(YearMonth.of(2015, 12), sibling.id)
            feeDecision(
                FiniteDateRange(LocalDate.of(2014, 1, 1), LocalDate.of(2014, 12, 31)),
                child.id,
            )
            invoice(YearMonth.of(2014, 12), child.id)
            correction(YearMonth.of(2014, 12), child.id)
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2014, 1, 1),
                    endDate = today.minusYears(10),
                ),
            )
        }
        val financeTables =
            setOf(
                "fee_decision",
                "fee_decision_child",
                "invoice",
                "invoice_row",
                "invoice_correction",
            )

        // The child's placement holds the rows of the sibling too
        assertEquals(
            emptyMap(),
            execute(guardian.id).deletedRowCountsByTable.filterKeys { it in financeTables },
        )

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE placement SET end_date = ${bind(today.minusYears(10).minusDays(1))} WHERE id = ${bind(placementId)}",
                )
            }
        }
        assertEquals(
            financeTables.associateWith { 2 },
            execute(guardian.id).deletedRowCountsByTable.filterKeys { it in financeTables },
        )
    }

    @Test
    fun `the loaded graph carries the integration facts of the target and of every child the own rows name`() {
        db.transaction { it.insertFamily() }
        val childFacts = IntegrationFacts(child.dateOfBirth, sentToKoski = true, sentToVarda = true)
        assertEquals(
            mapOf(
                guardian.id to
                    IntegrationFacts(
                        guardian.dateOfBirth,
                        sentToKoski = false,
                        sentToVarda = false,
                    ),
                child.id to childFacts,
            ),
            load(guardian.id).integrationFactsByPerson,
        )
        assertEquals(mapOf(child.id to childFacts), load(child.id).integrationFactsByPerson)
    }

    @Test
    fun `a child sent to Varda keeps the rows Varda read until the safe age, and a child never sent loses them without a freeze`() {
        val young = DevPerson(dateOfBirth = today.minusYears(7))
        db.transaction { tx ->
            tx.insert(young, DevPersonType.CHILD)
            tx.insertApplication(
                young.id,
                ApplicationStatus.CANCELLED,
                sentDate = longAgo.toLocalDate(),
            )
            tx.execute {
                sql(
                    "INSERT INTO varda_state (child_id, state, last_success_at) VALUES (${bind(young.id)}, NULL, now())",
                )
            }
        }
        assertEquals(true, load(young.id).integrationFactsByPerson.getValue(young.id).sentToVarda)
        // The application expired ten years after it was sent, but Varda has read it
        assertEquals(emptyMap(), execute(young.id).deletedRowCountsByTable)
        assertEquals(noFreezes, freezes(young.id))

        db.transaction { tx ->
            tx.execute { sql("DELETE FROM varda_state WHERE child_id = ${bind(young.id)}") }
        }
        val result = execute(young.id)
        assertEquals(mapOf("application" to 1), result.deletedRowCountsByTable)
        assertEquals(emptyList(), result.childrenFrozenForVarda)
        assertEquals(noFreezes, freezes(young.id))
    }

    @Test
    fun `a child sent to Koski keeps the child row with the sync state until the safe age, though nothing Koski read remains`() {
        val young = DevPerson(dateOfBirth = today.minusYears(SAFE_DATA_REMOVAL_AGE))
        val old = DevPerson(dateOfBirth = today.minusYears(SAFE_DATA_REMOVAL_AGE).minusDays(1))
        db.transaction { tx ->
            for (person in listOf(young, old)) {
                tx.insert(person, DevPersonType.CHILD)
                tx.execute {
                    sql(
                        """
INSERT INTO koski_study_right (child_id, unit_id, type, payload, version, data_version)
VALUES (${bind(person.id)}, ${bind(daycare.id)}, 'PRESCHOOL', '{}', 0, 1)
""",
                    )
                }
            }
            tx.setCreatedLongAgo(young.id, old.id)
        }

        assertEquals(emptyMap(), execute(young.id).deletedRowCountsByTable)
        assertEquals(
            mapOf("koski_study_right" to 1, "child" to 1, "person" to 1),
            execute(old.id).deletedRowCountsByTable,
        )
    }

    @Test
    fun `an open-ended income waits six years after it started, and five years and a month after the last finance decision naming its person`() {
        val fiveYearsAndAMonthAgo = today.minusYears(5).minusMonths(1)
        fun openEndedIncome(personId: PersonId, validFrom: LocalDate) =
            DevIncome(
                personId = personId,
                validFrom = validFrom,
                validTo = null,
                modifiedBy = employee.evakaUserId,
            )
        val undecided = DevPerson(dateOfBirth = LocalDate.of(1980, 1, 1))
        db.transaction { tx ->
            tx.insert(undecided, DevPersonType.RAW_ROW)
            tx.insert(openEndedIncome(undecided.id, LocalDate.of(2014, 1, 1)))
        }
        // No decision applied the income
        assertEquals(1, execute(undecided.id).deletedRowCountsByTable["income"])

        val feeDecisionId = db.transaction { tx ->
            tx.insert(openEndedIncome(guardian.id, LocalDate.of(2014, 1, 1)))
            tx.insert(
                DevFeeDecision(
                    validDuring = FiniteDateRange(LocalDate.of(2014, 1, 1), fiveYearsAndAMonthAgo),
                    headOfFamilyId = otherGuardian.id,
                    partnerId = guardian.id,
                ),
            )
        }
        val voucherValueDecisionId = db.transaction { tx ->
            tx.insert(
                DevVoucherValueDecision(
                    validFrom = LocalDate.of(2014, 1, 1),
                    validTo = LocalDate.of(2014, 12, 31),
                    headOfFamilyId = guardian.id,
                    childId = child.id,
                    placementUnitId = daycare.id,
                ),
            )
        }
        fun endDecisions(feeDecisionEnd: LocalDate, voucherValueDecisionEnd: LocalDate) =
            db.transaction { tx ->
                tx.execute {
                    sql(
                        "UPDATE fee_decision SET valid_during = daterange(lower(valid_during), ${bind(feeDecisionEnd)}, '[]') WHERE id = ${bind(feeDecisionId)}",
                    )
                }
                tx.execute {
                    sql(
                        "UPDATE voucher_value_decision SET valid_to = ${bind(voucherValueDecisionEnd)} WHERE id = ${bind(voucherValueDecisionId)}",
                    )
                }
            }

        // The fee decision names the guardian as the partner
        assertEquals(null, execute(guardian.id).deletedRowCountsByTable["income"])

        // The voucher value decision names the guardian as the head of family
        endDecisions(LocalDate.of(2014, 12, 31), fiveYearsAndAMonthAgo)
        assertEquals(null, execute(guardian.id).deletedRowCountsByTable["income"])

        endDecisions(LocalDate.of(2014, 12, 31), fiveYearsAndAMonthAgo.minusDays(1))
        assertEquals(1, execute(guardian.id).deletedRowCountsByTable["income"])

        // A newer income waits six years after its own start, however old the decisions are
        db.transaction { it.insert(openEndedIncome(guardian.id, today.minusYears(6))) }
        assertEquals(null, execute(guardian.id).deletedRowCountsByTable["income"])
    }

    @Test
    fun `a fee alteration is kept ten years after the child's last placement and ten years after its own end, or after its start when it has no end`() {
        val alterationId = db.transaction { tx ->
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2012, 8, 1),
                    endDate = LocalDate.of(2014, 7, 31),
                ),
            )
            tx.insert(
                DevFeeAlteration(
                    personId = child.id,
                    type = FeeAlterationType.DISCOUNT,
                    amount = 50.0,
                    isAbsolute = false,
                    validFrom = today.minusYears(1),
                    validTo = null,
                    modifiedBy = employee.evakaUserId,
                ),
            )
        }

        // The placements ended long ago, but the alteration is recent
        assertEquals(null, execute(child.id).deletedRowCountsByTable["fee_alteration"])

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE fee_alteration SET valid_from = ${bind(today.minusYears(10).minusDays(1))} WHERE id = ${bind(alterationId)}",
                )
            }
        }
        assertEquals(1, execute(child.id).deletedRowCountsByTable["fee_alteration"])
    }

    @Test
    fun `attendances and reservations are kept five years after the child's last placement`() {
        val placementId = db.transaction { tx ->
            val date = LocalDate.of(2020, 9, 1)
            tx.insert(
                DevChildAttendance(
                    childId = child.id,
                    unitId = daycare.id,
                    date = date,
                    arrived = LocalTime.of(8, 0),
                    departed = LocalTime.of(16, 0),
                ),
            )
            tx.insert(
                DevReservation(
                    childId = child.id,
                    date = date,
                    startTime = LocalTime.of(8, 0),
                    endTime = LocalTime.of(16, 0),
                    createdBy = employee.evakaUserId,
                ),
            )
            tx.insert(
                DevPlacement(
                    childId = child.id,
                    unitId = daycare.id,
                    startDate = LocalDate.of(2019, 8, 1),
                    endDate = today.minusYears(5),
                ),
            )
        }

        assertEquals(emptyMap(), execute(child.id).deletedRowCountsByTable)

        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE placement SET end_date = ${bind(today.minusYears(5).minusDays(1))} WHERE id = ${bind(placementId)}",
                )
            }
        }
        assertEquals(
            mapOf("child_attendance" to 1, "attendance_reservation" to 1),
            execute(child.id).deletedRowCountsByTable,
        )
    }

    @Test
    fun `a service application expires five years after its requested start whether or not the child is still placed, but waits while a sent fee or voucher value decision of the child covers days from that start`() {
        val applicationStart = today.minusYears(5)
        val pastFiveYears = applicationStart.minusDays(1)
        val (applicationId, feeDecisionId, voucherValueDecisionId) =
            db.transaction { tx ->
                tx.insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = LocalDate.of(2019, 8, 1),
                        endDate = today.plusYears(1),
                    ),
                )
                fun feeDecision(status: FeeDecisionStatus, validDuring: FiniteDateRange) =
                    tx.insert(
                            DevFeeDecision(
                                status = status,
                                validDuring = validDuring,
                                headOfFamilyId = guardian.id,
                            ),
                        )
                        .also {
                            tx.insert(
                                DevFeeDecisionChild(
                                    feeDecisionId = it,
                                    childId = child.id,
                                    placementUnitId = daycare.id,
                                ),
                            )
                        }
                feeDecision(
                    FeeDecisionStatus.SENT,
                    FiniteDateRange(pastFiveYears.minusYears(1), pastFiveYears.minusDays(1)),
                )
                val feeDecisionId =
                    feeDecision(FeeDecisionStatus.DRAFT, FiniteDateRange(pastFiveYears, today))
                val voucherValueDecisionId =
                    tx.insert(
                        DevVoucherValueDecision(
                            validFrom = pastFiveYears,
                            validTo = today,
                            headOfFamilyId = guardian.id,
                            childId = child.id,
                            placementUnitId = daycare.id,
                        ),
                    )
                val applicationId =
                    tx.insert(
                        DevServiceApplication(
                            sentAt =
                                HelsinkiDateTime.of(
                                    applicationStart.minusMonths(1),
                                    LocalTime.NOON,
                                ),
                            personId = guardian.id,
                            childId = child.id,
                            startDate = applicationStart,
                            serviceNeedOptionId = snDefaultDaycare.id,
                            decisionStatus = ServiceApplicationDecisionStatus.ACCEPTED,
                            decidedBy = employee.id,
                            decidedAt =
                                HelsinkiDateTime.of(applicationStart.minusDays(14), LocalTime.NOON),
                        ),
                    )
                Triple(applicationId, feeDecisionId, voucherValueDecisionId)
            }
        fun setStatuses(
            feeDecisionStatus: FeeDecisionStatus,
            voucherValueDecisionStatus: VoucherValueDecisionStatus,
        ) = db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE fee_decision SET status = ${bind(feeDecisionStatus)} WHERE id = ${bind(feeDecisionId)}",
                )
            }
            tx.execute {
                sql(
                    "UPDATE voucher_value_decision SET status = ${bind(voucherValueDecisionStatus)} WHERE id = ${bind(voucherValueDecisionId)}",
                )
            }
        }

        // Five years have not yet passed since the requested start
        assertEquals(emptyMap(), execute(child.id).deletedRowCountsByTable)

        // Past the five years, a sent decision covering the start keeps it
        db.transaction { tx ->
            tx.execute {
                sql(
                    "UPDATE service_application SET start_date = ${bind(pastFiveYears)} WHERE id = ${bind(applicationId)}",
                )
            }
        }
        setStatuses(FeeDecisionStatus.SENT, VoucherValueDecisionStatus.DRAFT)
        assertEquals(emptyMap(), execute(child.id).deletedRowCountsByTable)
        setStatuses(FeeDecisionStatus.DRAFT, VoucherValueDecisionStatus.SENT)
        assertEquals(emptyMap(), execute(child.id).deletedRowCountsByTable)

        // Neither drafts nor a sent decision that ended before the start keep it, nor does the
        // ongoing placement
        setStatuses(FeeDecisionStatus.DRAFT, VoucherValueDecisionStatus.DRAFT)
        assertEquals(
            mapOf("service_application" to 1),
            execute(child.id).deletedRowCountsByTable,
        )
    }

    @Test
    fun `an income statement draft expires a year after it was created, a sent one a fee decision other than an ignored one overlaps ten years after its period, and any other a year after it was sent`() {
        fun statement(
            status: IncomeStatementStatus,
            createdAt: HelsinkiDateTime,
            start: LocalDate,
            end: LocalDate? = null,
        ) =
            DevIncomeStatement(
                personId = guardian.id,
                data = IncomeStatementBody.HighestFee(start, end),
                status = status,
                sentAt = createdAt.takeIf { status != IncomeStatementStatus.DRAFT },
                handlerId = employee.id.takeIf { status == IncomeStatementStatus.HANDLED },
                handledAt = createdAt.takeIf { status == IncomeStatementStatus.HANDLED },
                createdAt = createdAt,
                modifiedAt = createdAt,
            )
        fun handled(sentAt: LocalDate, start: LocalDate, end: LocalDate? = null) =
            statement(
                IncomeStatementStatus.HANDLED,
                HelsinkiDateTime.of(sentAt, LocalTime.NOON),
                start,
                end,
            )
        val expiredDraft =
            statement(
                IncomeStatementStatus.DRAFT,
                HelsinkiDateTime.of(today.minusYears(1).minusDays(1), LocalTime.NOON),
                start = today,
            )
        val recentDraft =
            statement(
                IncomeStatementStatus.DRAFT,
                HelsinkiDateTime.of(today.minusYears(1), LocalTime.NOON),
                start = today,
            )
        // The fee decision below, which names the guardian as the partner, overlaps these two
        val expiredDecided = handled(LocalDate.of(2015, 1, 1), today.minusYears(11).minusDays(1))
        val recentDecided = handled(LocalDate.of(2015, 1, 1), today.minusYears(11))
        val expiredUndecided =
            handled(
                today.minusYears(1).minusDays(1),
                LocalDate.of(2020, 1, 1),
                LocalDate.of(2020, 12, 31),
            )
        val recentUndecided =
            handled(today.minusYears(1), LocalDate.of(2020, 1, 1), LocalDate.of(2020, 12, 31))
        // Only the ignored fee decision below overlaps this one
        val expiredIgnored =
            handled(
                today.minusYears(1).minusDays(1),
                LocalDate.of(2018, 1, 1),
                LocalDate.of(2018, 12, 31),
            )
        val unhandled =
            statement(
                IncomeStatementStatus.SENT,
                longAgo,
                LocalDate.of(2020, 1, 1),
                LocalDate.of(2020, 12, 31),
            )
        db.transaction { tx ->
            for (statement in
                listOf(
                    expiredDraft,
                    recentDraft,
                    expiredDecided,
                    recentDecided,
                    expiredUndecided,
                    recentUndecided,
                    expiredIgnored,
                    unhandled,
                )) {
                tx.insert(statement)
            }
            tx.insert(
                DevFeeDecision(
                    validDuring =
                        FiniteDateRange(LocalDate.of(2015, 1, 1), LocalDate.of(2015, 12, 31)),
                    headOfFamilyId = otherGuardian.id,
                    partnerId = guardian.id,
                ),
            )
            tx.insert(
                DevFeeDecision(
                    validDuring =
                        FiniteDateRange(LocalDate.of(2018, 1, 1), LocalDate.of(2018, 12, 31)),
                    headOfFamilyId = guardian.id,
                    status = FeeDecisionStatus.IGNORED,
                ),
            )
        }

        assertEquals(mapOf("income_statement" to 4), execute(guardian.id).deletedRowCountsByTable)
        assertEquals(
            setOf(recentDraft.id, recentDecided.id, recentUndecided.id, unhandled.id),
            db.read { tx ->
                tx.createQuery {
                        sql(
                            "SELECT id FROM income_statement WHERE person_id = ${bind(guardian.id)}",
                        )
                    }
                    .toSet<IncomeStatementId>()
            },
        )
    }

    private fun Database.Transaction.setCreatedLongAgo(vararg ids: PersonId) = execute {
        sql("UPDATE person SET created = ${bind(longAgo)} WHERE id = ANY(${bind(ids.toList())})")
    }

    private data class Family(
        val lastPlacementEnd: LocalDate,
        val applicationId: ApplicationId,
        val placementIds: List<PlacementId>,
        val documentId: ChildDocumentId,
        val imageId: ChildImageId,
        val partnershipId: PartnershipId,
        val voucherValueDecisionId: VoucherValueDecisionId,
    )

    private val retentionDays = 3650

    private val templateContent =
        DocumentTemplateContent(
            listOf(
                Section(
                    id = "s1",
                    label = "s1",
                    questions = listOf(Question.TextQuestion(id = "q1", label = "q1")),
                ),
            ),
        )
    private val documentContent =
        DocumentContent(
            answers = listOf(AnsweredQuestion.TextAnswer(questionId = "q1", answer = "answer")),
        )

    private fun devDocumentTemplate(
        type: ChildDocumentType = ChildDocumentType.PEDAGOGICAL_ASSESSMENT,
        archiveExternally: Boolean = false,
        basis: DocumentDeletionBasis = DocumentDeletionBasis.PLACEMENT_END,
        retentionDays: Int = this.retentionDays,
    ) =
        DevDocumentTemplate(
            type = type,
            validity = DateRange(LocalDate.of(2012, 1, 1), null),
            content = templateContent,
            archiveExternally = archiveExternally,
            processDefinitionNumber = "12.06.01".takeIf { archiveExternally },
            archiveDurationMonths = 120.takeIf { archiveExternally },
            deletionRetentionBasis = basis,
            deletionRetentionDays = retentionDays,
            endDecisionWhenUnitChanges = false.takeIf { type == ChildDocumentType.OTHER_DECISION },
        )

    private fun acceptedDecision() =
        DevChildDocumentDecision(
            createdBy = employee.id,
            modifiedBy = employee.id,
            status = ChildDocumentDecisionStatus.ACCEPTED,
            validity = DateRange(longAgo.toLocalDate(), null),
            daycareId = daycare.id,
        )

    /**
     * A completed document with a published PDF, read by the guardian, long ago. A decision
     * document has a decision made by the employee.
     */
    private fun Database.Transaction.insertDocument(
        templateId: DocumentTemplateId,
        documentKey: String,
        decision: DevChildDocumentDecision? = null,
    ): ChildDocumentId {
        val documentId =
            insert(
                DevChildDocument(
                    status = DocumentStatus.COMPLETED,
                    childId = child.id,
                    templateId = templateId,
                    content = documentContent,
                    modifiedAt = longAgo,
                    modifiedBy = employee.evakaUserId,
                    contentLockedAt = longAgo,
                    contentLockedBy = employee.id,
                    decisionMaker = employee.id.takeIf { decision != null },
                    decision = decision,
                    publishedVersions =
                        listOf(
                            DevChildDocumentPublishedVersion(
                                versionNumber = 1,
                                createdAt = longAgo,
                                createdBy = employee.evakaUserId,
                                publishedContent = documentContent,
                                documentKey = documentKey,
                            ),
                        ),
                ),
            )
        execute {
            sql(
                "INSERT INTO child_document_read (document_id, person_id) VALUES (${bind(documentId)}, ${bind(guardian.id)})",
            )
        }
        return documentId
    }

    /**
     * An application made by the guardian in 2012 with the other guardian on it, with a note, a
     * placement plan, a placement draft and a decision with PDFs for both guardians, which has been
     * archived unless it is pending
     */
    private fun Database.Transaction.insertApplicationTree(
        status: ApplicationStatus = ApplicationStatus.ACTIVE,
        decisionStatus: DecisionStatus = DecisionStatus.ACCEPTED,
        decisionArchived: Boolean = decisionStatus != DecisionStatus.PENDING,
    ): ApplicationId {
        val applicationId =
            insertTestApplication(
                type = ApplicationType.DAYCARE,
                sentDate = LocalDate.of(2012, 4, 1),
                status = status,
                confidential = false,
                guardianId = guardian.id,
                childId = child.id,
                otherGuardians = setOf(otherGuardian.id),
                document =
                    DaycareFormV0(
                        type = ApplicationType.DAYCARE,
                        child = ApplicationFormChild(dateOfBirth = null),
                        guardian = Adult(),
                        apply = Apply(preferredUnits = listOf(daycare.id)),
                    ),
                modifiedAt = HelsinkiDateTime.of(LocalDate.of(2012, 5, 1), LocalTime.NOON),
            )
        execute {
            sql(
                """
INSERT INTO application_note (application_id, content, created_by, modified_by, modified_at)
VALUES (${bind(applicationId)}, 'note', ${bind(employee.evakaUserId)}, ${bind(employee.evakaUserId)}, ${bind(longAgo)})
""",
            )
        }
        insert(DevPlacementPlan(applicationId = applicationId, unitId = daycare.id))
        insert(
            DevPlacementDraft(
                applicationId = applicationId,
                unitId = daycare.id,
                startDate = LocalDate.of(2012, 8, 1),
                createdBy = employee.evakaUserId,
                modifiedBy = employee.evakaUserId,
            ),
        )
        val decisionId =
            insertTestDecision(
                TestDecision(
                    createdBy = employee.evakaUserId,
                    sentDate = LocalDate.of(2012, 6, 1),
                    unitId = daycare.id,
                    applicationId = applicationId,
                    type = DecisionType.DAYCARE,
                    startDate = LocalDate.of(2012, 8, 1),
                    endDate = LocalDate.of(2013, 7, 31),
                    status = decisionStatus,
                    documentKey = "decision.pdf",
                ),
            )
        execute {
            sql(
                "UPDATE decision SET other_guardian_document_key = 'decision-other-guardian.pdf', archived_at = ${bind(decisionArchivedAt.takeIf { decisionArchived })} WHERE id = ${bind(decisionId)}",
            )
        }
        return applicationId
    }

    private fun Database.Transaction.insertApplication(
        childId: ChildId,
        status: ApplicationStatus,
        sentDate: LocalDate?,
    ): ApplicationId =
        insertTestApplication(
            type = ApplicationType.DAYCARE,
            sentDate = sentDate,
            status = status,
            confidential = false,
            guardianId = guardian.id,
            childId = childId,
            document =
                DaycareFormV0(
                    type = ApplicationType.DAYCARE,
                    child = ApplicationFormChild(dateOfBirth = null),
                    guardian = Adult(),
                    apply = Apply(preferredUnits = listOf(daycare.id)),
                ),
            modifiedAt = now,
        )

    /**
     * The child's two placements, the last of them from the application, and the family's data
     * around them: the integration state, an image, a document, guardianships, a family contact, a
     * parentship, a partnership, a fee decision, incomes, an income statement, and a message thread
     * about the application
     */
    private fun Database.Transaction.insertFamily(
        lastPlacementEnd: LocalDate = LocalDate.of(2015, 6, 30),
    ): Family {
        val applicationId = insertApplicationTree()
        val placementIds =
            listOf(
                insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = LocalDate.of(2012, 8, 1),
                        endDate = LocalDate.of(2013, 7, 31),
                    ),
                ),
                insert(
                    DevPlacement(
                        childId = child.id,
                        unitId = daycare.id,
                        startDate = lastPlacementEnd.minusYears(1),
                        endDate = lastPlacementEnd,
                        source = PlacementSource.APPLICATION,
                        sourceApplicationId = applicationId,
                    ),
                ),
            )
        insert(
            DevServiceNeed(
                placementId = placementIds.first(),
                startDate = LocalDate.of(2012, 8, 1),
                endDate = LocalDate.of(2013, 7, 31),
                optionId = snDefaultDaycare.id,
                confirmedBy = employee.evakaUserId,
            ),
        )
        insert(
            DevDaycareGroupPlacement(
                daycarePlacementId = placementIds.last(),
                daycareGroupId = group.id,
                startDate = lastPlacementEnd.minusYears(1),
                endDate = lastPlacementEnd,
            ),
        )
        insert(
            DevBackupCare(
                childId = child.id,
                unitId = daycare.id,
                period = FiniteDateRange(lastPlacementEnd.minusMonths(1), lastPlacementEnd),
            ),
        )
        execute {
            sql(
                """
INSERT INTO koski_study_right (child_id, unit_id, type, payload, version, data_version)
VALUES (${bind(child.id)}, ${bind(daycare.id)}, 'PRESCHOOL', '{}', 0, 1)
""",
            )
        }
        execute {
            sql(
                """
INSERT INTO koski_upload_error (child_id, unit_id, type, error, status_code, errored_at, errored_since)
VALUES (${bind(child.id)}, ${bind(daycare.id)}, 'PRESCHOOL', 'failed', 500, now(), now())
""",
            )
        }
        execute {
            sql(
                "INSERT INTO varda_state (child_id, state, last_success_at) VALUES (${bind(child.id)}, NULL, now())",
            )
        }
        val imageId = insertChildImage(child.id)
        val documentId = insertDocument(insert(devDocumentTemplate()), documentKey = "document.pdf")
        insert(DevGuardian(guardianId = guardian.id, childId = child.id))
        insert(DevGuardian(guardianId = otherGuardian.id, childId = child.id))
        insert(
            DevFamilyContact(
                id = UUID.randomUUID(),
                childId = child.id,
                contactPersonId = otherGuardian.id,
                priority = 1,
            ),
        )
        insert(
            DevFridgeChild(
                childId = child.id,
                headOfChild = guardian.id,
                startDate = child.dateOfBirth,
                endDate = child.dateOfBirth.plusYears(18).minusDays(1),
            ),
        )
        execute {
            sql(
                "UPDATE fridge_child SET create_source = 'APPLICATION', created_by_application = ${bind(applicationId)} WHERE child_id = ${bind(child.id)}",
            )
        }
        val partnershipId =
            insert(
                DevFridgePartnership(
                    first = guardian.id,
                    second = otherGuardian.id,
                    startDate = LocalDate.of(2012, 1, 1),
                    endDate = LocalDate.of(2015, 12, 31),
                    createdAt = longAgo,
                ),
            )
        execute {
            sql(
                "UPDATE fridge_partner SET create_source = 'APPLICATION', created_from_application = ${bind(applicationId)} WHERE partnership_id = ${bind(partnershipId)}",
            )
        }
        val feeDecisionId =
            insert(
                DevFeeDecision(
                    validDuring =
                        FiniteDateRange(LocalDate.of(2013, 1, 1), LocalDate.of(2013, 12, 31)),
                    headOfFamilyId = guardian.id,
                    partnerId = otherGuardian.id,
                    documentKey = "fee-decision.pdf",
                ),
            )
        insert(
            DevFeeDecisionChild(
                feeDecisionId = feeDecisionId,
                childId = child.id,
                placementUnitId = daycare.id,
            ),
        )
        val voucherValueDecisionId =
            insert(
                DevVoucherValueDecision(
                    validFrom = lastPlacementEnd.minusYears(1),
                    validTo = lastPlacementEnd,
                    headOfFamilyId = guardian.id,
                    partnerId = otherGuardian.id,
                    childId = child.id,
                    childDateOfBirth = child.dateOfBirth,
                    placementUnitId = daycare.id,
                    documentKey = "value-decision.pdf",
                ),
            )
        val incomeId =
            insert(
                DevIncome(
                    personId = guardian.id,
                    validFrom = LocalDate.of(2013, 1, 1),
                    validTo = LocalDate.of(2013, 12, 31),
                    modifiedBy = employee.evakaUserId,
                ),
            )
        execute {
            sql(
                "UPDATE income SET application_id = ${bind(applicationId)} WHERE id = ${bind(incomeId)}",
            )
        }
        insert(
            DevIncome(
                personId = guardian.id,
                validFrom = LocalDate.of(2024, 1, 1),
                validTo = null,
                modifiedBy = employee.evakaUserId,
            ),
        )
        insert(
            DevIncomeStatement(
                personId = guardian.id,
                data =
                    IncomeStatementBody.HighestFee(
                        LocalDate.of(2013, 1, 1),
                        LocalDate.of(2013, 12, 31),
                    ),
                createdAt = longAgo,
                modifiedAt = longAgo,
                status = IncomeStatementStatus.HANDLED,
                sentAt = longAgo,
                handlerId = employee.id,
                handledAt = longAgo,
            ),
        )
        createPersonMessageAccount(guardian.id)
        execute {
            sql(
                """
INSERT INTO message_thread (message_type, title, urgent, is_copy, application_id, sensitive)
VALUES ('MESSAGE', 'About the application', false, false, ${bind(applicationId)}, false)
""",
            )
        }
        return Family(
            lastPlacementEnd,
            applicationId,
            placementIds,
            documentId,
            imageId,
            partnershipId,
            voucherValueDecisionId,
        )
    }

    /**
     * Inserts rows of the child's support, absences, care arrangements, notes, foster parents and
     * guardian blocklist, one per table, dated within [period]
     */
    private fun insertCareAndSupportRows(period: FiniteDateRange) {
        val at = HelsinkiDateTime.of(period.end, LocalTime.NOON)
        insertSpecialDiets(db)
        insertNekkuSpecialDietChoice(
            db,
            child.id,
            "2",
            "56789ABC-DEF0-1234-5678-9ABCDEF01234",
            "value",
        )
        db.transaction { tx ->
            tx.insert(DevAssistanceFactor(childId = child.id, validDuring = period))
            tx.insert(DevDaycareAssistance(childId = child.id, validDuring = period))
            tx.insert(DevPreschoolAssistance(childId = child.id, validDuring = period))
            tx.insert(
                DevOtherAssistanceMeasure(
                    childId = child.id,
                    validDuring = period,
                    type = OtherAssistanceMeasureType.TRANSPORT_BENEFIT,
                ),
            )
            tx.insert(
                DevAssistanceNeedVoucherCoefficient(childId = child.id, validityPeriod = period),
            )
            tx.insert(
                DevAssistanceActionOption(
                    id = AssistanceActionOptionId(UUID.randomUUID()),
                    value = "SPECIAL_GROUP",
                ),
            )
            tx.insert(
                DevAssistanceAction(
                    childId = child.id,
                    startDate = period.start,
                    endDate = period.end,
                    actions = setOf("SPECIAL_GROUP"),
                ),
            )
            val pedagogicalDocumentId =
                tx.insert(
                    DevPedagogicalDocument(
                        id = PedagogicalDocumentId(UUID.randomUUID()),
                        childId = child.id,
                        description = "description",
                        createdAt = at,
                        modifiedAt = at,
                    ),
                )
            tx.execute {
                sql(
                    """
INSERT INTO pedagogical_document_read (pedagogical_document_id, person_id, read_at)
VALUES (${bind(pedagogicalDocumentId)}, ${bind(guardian.id)}, ${bind(at)})
""",
                )
            }
            tx.insertAbsenceApplication(
                AbsenceApplicationCreateRequest(
                    childId = child.id,
                    startDate = period.end.minusDays(4),
                    endDate = period.end,
                    description = "description",
                ),
                createdAt = at,
                createdBy = employee.evakaUserId,
            )
            tx.insert(
                DevFosterParent(
                    childId = child.id,
                    parentId = otherGuardian.id,
                    validDuring = period.asDateRange(),
                    modifiedAt = at,
                    modifiedBy = employee.evakaUserId,
                ),
            )
            tx.insert(
                DevAbsence(
                    childId = child.id,
                    date = period.end,
                    absenceCategory = AbsenceCategory.BILLABLE,
                    modifiedAt = at,
                    modifiedBy = employee.evakaUserId,
                ),
            )
            tx.insert(
                DevDailyServiceTimes(childId = child.id, validityPeriod = period.asDateRange()),
            )
            val questionnaire =
                DevHolidayQuestionnaire(
                    type = QuestionnaireType.FIXED_PERIOD,
                    periodOptions = listOf(period),
                    periodOptionLabel = Translatable("", "", ""),
                    period = null,
                    absenceTypeThreshold = null,
                )
            tx.insert(questionnaire)
            tx.insert(
                DevHolidayQuestionnaireAnswer(
                    modifiedBy = employee.evakaUserId,
                    questionnaireId = questionnaire.id,
                    childId = child.id,
                    fixedPeriod = period,
                ),
            )
            tx.insert(
                DevBackupPickup(
                    id = BackupPickupId(UUID.randomUUID()),
                    childId = child.id,
                    name = "name",
                    phone = "0401234567",
                ),
            )
            // The note expires a day after its last change whatever the placements, so it is kept
            // only when the period ends yesterday or later
            tx.execute {
                sql(
                    """
INSERT INTO child_daily_note (child_id, note, reminder_note, modified_at)
VALUES (${bind(child.id)}, 'note', '', ${bind(at)})
""",
                )
            }
            tx.createChildStickyNote(child.id, ChildStickyNoteBody("note", period.end))
            val calendarEventId =
                tx.insert(
                    DevCalendarEvent(
                        title = "title",
                        description = "description",
                        period = period,
                        modifiedAt = at,
                        modifiedBy = employee.evakaUserId,
                        eventType = CalendarEventType.DISCUSSION_SURVEY,
                    ),
                )
            tx.insert(
                DevCalendarEventTime(
                    calendarEventId = calendarEventId,
                    date = period.end,
                    start = LocalTime.of(9, 0),
                    end = LocalTime.of(10, 0),
                    childId = child.id,
                    modifiedBy = employee.evakaUserId,
                    modifiedAt = at,
                ),
            )
            // Someone other than the family's guardians, because blocking a guardian deletes the
            // guardianship
            val blockedGuardian = DevPerson()
            tx.insert(blockedGuardian, DevPersonType.RAW_ROW)
            tx.blockGuardian(childId = child.id, guardianId = blockedGuardian.id)
        }
    }
}
