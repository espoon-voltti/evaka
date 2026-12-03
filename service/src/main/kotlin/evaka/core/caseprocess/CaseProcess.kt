// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.caseprocess

import evaka.core.document.childdocument.ChildDocumentDetails
import evaka.core.document.childdocument.DocumentStatus
import evaka.core.document.isLastStep
import evaka.core.document.isMultiStep
import evaka.core.shared.ApplicationId
import evaka.core.shared.ArchiveProcessType
import evaka.core.shared.CaseProcessId
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.DocumentProcessId
import evaka.core.shared.EvakaUserId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.FeeDecisionId
import evaka.core.shared.VoucherValueDecisionId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.db.DatabaseEnum
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.user.EvakaUser
import org.jdbi.v3.json.Json

data class CaseProcessParams(
    val organization: String,
    val processDefinitionNumber: String,
    val archiveDurationMonths: Int,
    val year: Int,
)

class CaseProcessMetadataService(private val featureConfig: FeatureConfig) {
    fun getProcessParams(processType: ArchiveProcessType, year: Int): CaseProcessParams? {
        val config = featureConfig.archiveMetadataConfigs(processType, year) ?: return null
        return CaseProcessParams(
            organization = featureConfig.archiveMetadataOrganization,
            processDefinitionNumber = config.processDefinitionNumber,
            archiveDurationMonths = config.archiveDurationMonths,
            year = year,
        )
    }
}

data class CaseProcess(
    val id: CaseProcessId,
    val caseIdentifier: String,
    val processDefinitionNumber: String,
    val year: Int,
    val number: Int,
    val organization: String,
    val archiveDurationMonths: Int?,
    val migrated: Boolean,
    @Json val history: List<CaseProcessHistoryRow>,
)

data class CaseProcessHistoryRow(
    val rowIndex: Int,
    val state: CaseProcessState,
    val enteredAt: HelsinkiDateTime,
    val enteredBy: EvakaUser,
)

enum class CaseProcessState : DatabaseEnum {
    INITIAL,
    PREPARATION,
    DECIDING,
    COMPLETED;

    // enum name is different from kotlin type because of legacy reasons
    override val sqlType: String = "archived_process_state"
}

fun Database.Transaction.insertCaseProcess(
    params: CaseProcessParams,
    migrated: Boolean = false,
): CaseProcess =
    insertCaseProcess(
        processDefinitionNumber = params.processDefinitionNumber,
        year = params.year,
        organization = params.organization,
        archiveDurationMonths = params.archiveDurationMonths,
        migrated = migrated,
    )

fun Database.Transaction.insertCaseProcess(
    processDefinitionNumber: String,
    year: Int,
    organization: String,
    archiveDurationMonths: Int,
    migrated: Boolean = false,
    documentProcessId: DocumentProcessId? = null,
): CaseProcess {
    execute {
        sql(
            "SELECT pg_advisory_xact_lock(hashtext(${bind(processDefinitionNumber)}), ${bind(year)})",
        )
    }
    return createQuery {
        sql(
            """
    INSERT INTO case_process (process_definition_number, year, number, organization, archive_duration_months, migrated, document_process_id)
    VALUES (
        ${bind(processDefinitionNumber)}, 
        ${bind(year)},
        coalesce((
            SELECT max(number)
            FROM case_process
            WHERE process_definition_number = ${bind(processDefinitionNumber)} AND year = ${bind(year)}
        ), 0) + 1,
        ${bind(organization)},
        ${bind(archiveDurationMonths)},
        ${bind(migrated)},
        ${bind(documentProcessId)}
    )
    RETURNING id, case_identifier, process_definition_number, year, number, organization, archive_duration_months, migrated, '[]'::jsonb AS history
""",
        )
    }
        .exactlyOne()
}

fun Database.Read.getCaseProcess(id: CaseProcessId): CaseProcess? = createQuery {
    sql(
        """
    SELECT
        ap.id,
        ap.case_identifier,
        ap.process_definition_number,
        ap.year,
        ap.number,
        ap.organization,
        ap.archive_duration_months,
        ap.migrated,
    (
        SELECT coalesce(
            jsonb_agg(jsonb_build_object(
                'rowIndex', row_index,
                'state', state,
                'enteredAt', entered_at,
                'enteredBy', jsonb_build_object(
                    'id', eu.id, 'name', eu.name, 'type', eu.type
                )
            ) ORDER BY row_index),
            '[]'::jsonb
        )
        FROM case_process_history aph
        JOIN public.evaka_user eu on eu.id = aph.entered_by
        WHERE aph.process_id = ap.id
    ) AS history
    FROM case_process ap
    WHERE ap.id = ${bind(id)}
""",
    )
}
    .exactlyOneOrNull()

fun Database.Read.getCaseProcessByChildDocumentId(documentId: ChildDocumentId): CaseProcess? {
    return createQuery {
        sql("SELECT process_id FROM child_document WHERE id = ${bind(documentId)}")
    }
        .exactlyOneOrNull<CaseProcessId?>()
        ?.let { processId -> getCaseProcess(processId) }
}

/** Child documents belonging to a case process, in the order they were created. */
fun Database.Read.getCaseProcessDocuments(processId: CaseProcessId): List<ChildDocumentId> =
    createQuery {
        sql(
            "SELECT id FROM child_document WHERE process_id = ${bind(processId)} ORDER BY created_at",
        )
    }
    .toList()

fun Database.Read.getCaseProcessByApplicationId(applicationId: ApplicationId): CaseProcess? {
    return createQuery {
        sql("SELECT process_id FROM application WHERE id = ${bind(applicationId)}")
    }
        .exactlyOneOrNull<CaseProcessId?>()
        ?.let { processId -> getCaseProcess(processId) }
}

fun Database.Read.getCaseProcessByFeeDecisionId(feeDecisionId: FeeDecisionId): CaseProcess? {
    return createQuery {
        sql("SELECT process_id FROM fee_decision WHERE id = ${bind(feeDecisionId)}")
    }
        .exactlyOneOrNull<CaseProcessId?>()
        ?.let { processId -> getCaseProcess(processId) }
}

fun Database.Read.getCaseProcessByVoucherValueDecisionId(
    voucherValueDecisionId: VoucherValueDecisionId,
): CaseProcess? {
    return createQuery {
        sql(
            "SELECT process_id FROM voucher_value_decision WHERE id = ${bind(voucherValueDecisionId)}",
        )
    }
        .exactlyOneOrNull<CaseProcessId?>()
        ?.let { processId -> getCaseProcess(processId) }
}

/** Applications own their case process exclusively, so it always goes with them. */
fun Database.Transaction.deleteCaseProcesses(processIds: List<CaseProcessId>) {
    if (processIds.isEmpty()) return
    execute { sql("DELETE FROM case_process WHERE id = ANY(${bind(processIds)})") }
}

fun Database.Read.getChildDocumentCaseProcessId(documentId: ChildDocumentId): CaseProcessId? =
    createQuery {
        sql("SELECT process_id FROM child_document WHERE id = ${bind(documentId)}")
    }
    .exactlyOneOrNull()

/**
 * Deletes the given case processes, but only those that no longer have any document attached. A
 * case process may hold several documents, and the survivors would lose their case identifier.
 */
fun Database.Transaction.deleteOrphanedCaseProcesses(processIds: List<CaseProcessId>) {
    if (processIds.isEmpty()) return
    execute {
        sql(
            """
    DELETE FROM case_process cp
    WHERE cp.id = ANY(${bind(processIds)})
        AND NOT EXISTS (SELECT 1 FROM child_document cd WHERE cd.process_id = cp.id)
""",
        )
    }
}

fun Database.Transaction.insertCaseProcessHistoryRow(
    processId: CaseProcessId,
    state: CaseProcessState,
    now: HelsinkiDateTime,
    userId: EvakaUserId,
) {
    execute {
        sql(
            """
    INSERT INTO case_process_history (process_id, row_index, state, entered_at, entered_by) VALUES (
        ${bind(processId)},
        coalesce((
            SELECT max(row_index)
            FROM case_process_history
            WHERE process_id = ${bind(processId)}
        ), 0) + 1,
        ${bind(state)},
        ${bind(now)},
        ${bind(userId)}
    )
""",
        )
    }
}

fun updateDocumentCaseProcessHistory(
    tx: Database.Transaction,
    document: ChildDocumentDetails,
    newStatus: DocumentStatus,
    now: HelsinkiDateTime,
    userId: EvakaUserId,
) {
    // In a multi-step process the earlier steps only gather input for the case: the last step's
    // document drives the phases, and it keeps the case at least in preparation while it exists
    val step = document.template.process
    if (step != null && !step.isLastStep) return
    val minimumState =
        if (step != null && step.isMultiStep) CaseProcessState.PREPARATION
        else CaseProcessState.INITIAL

    val process = tx.getCaseProcessByChildDocumentId(document.id) ?: return

    val currentProcessState = process.history.lastOrNull()?.state ?: return
    val currentStateIndex = CaseProcessState.entries.indexOf(currentProcessState)

    val newProcessState =
        when (newStatus) {
            DocumentStatus.DRAFT -> {
                CaseProcessState.INITIAL
            }

            DocumentStatus.PREPARED -> {
                CaseProcessState.PREPARATION
            }

            DocumentStatus.CITIZEN_DRAFT -> {
                CaseProcessState.INITIAL
            }

            DocumentStatus.DECISION_PROPOSAL -> {
                CaseProcessState.PREPARATION
            }

            DocumentStatus.COMPLETED -> {
                // decision documents are completed only once the SFI message is sent
                if (document.template.type.decision) CaseProcessState.DECIDING
                else CaseProcessState.COMPLETED
            }
        }
    val newStateIndex = CaseProcessState.entries.indexOf(maxOf(newProcessState, minimumState))

    when {
        newStateIndex > currentStateIndex -> {
            // moving forwards
            tx.insertCaseProcessHistoryRow(
                processId = process.id,
                state = CaseProcessState.entries[newStateIndex],
                now = now,
                userId = userId,
            )
        }

        newStateIndex < currentStateIndex -> {
            // moving backwards
            tx.cancelLastCaseProcessHistoryRow(
                processId = process.id,
                stateToCancel = currentProcessState,
            )
        }
    }
}

fun autoCompleteDocumentCaseProcessHistory(
    tx: Database.Transaction,
    documentId: ChildDocumentId,
    now: HelsinkiDateTime,
) {
    val process = tx.getCaseProcessByChildDocumentId(documentId) ?: return
    val currentProcessState = process.history.lastOrNull()?.state ?: return

    if (currentProcessState != CaseProcessState.COMPLETED) {
        tx.insertCaseProcessHistoryRow(
            processId = process.id,
            state = CaseProcessState.COMPLETED,
            now = now,
            userId = AuthenticatedUser.SystemInternalUser.evakaUserId,
        )
    }
}

fun Database.Transaction.cancelLastCaseProcessHistoryRow(
    processId: CaseProcessId,
    stateToCancel: CaseProcessState,
) {
    createUpdate {
        sql(
            """
    DELETE FROM case_process_history aph
    WHERE aph.process_id = ${bind(processId)} AND aph.state = ${bind(stateToCancel)} AND 
        aph.row_index = (
            SELECT max(row_index) 
            FROM case_process_history
            WHERE process_id = ${bind(processId)}
        )
""",
        )
    }
        .updateExactlyOne()
}
