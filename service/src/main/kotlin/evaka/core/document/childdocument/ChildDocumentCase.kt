// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document.childdocument

import evaka.core.caseprocess.CaseProcessState
import evaka.core.document.ChildDocumentType
import evaka.core.document.DocumentProcessStep
import evaka.core.document.getDocumentProcesses
import evaka.core.shared.CaseProcessId
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.DocumentProcessId
import evaka.core.shared.DocumentProcessStepId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.db.Database
import evaka.core.shared.db.PredicateSql
import java.time.LocalDate
import org.jdbi.v3.json.Json

/**
 * A case of a child, opened by a child document whose template belongs to a process. The case's
 * documents are listed with the child's other documents; this holds the case itself and what staff
 * can do next.
 */
data class ChildDocumentCase(
    val id: CaseProcessId,
    val caseIdentifier: String,
    val childId: ChildId,
    val processId: DocumentProcessId?,
    val processName: String?,
    val stepCount: Int,
    val state: CaseProcessState,
    val closed: Boolean,
    /** Starting the step after the current one, or null when it can't start now */
    val nextStep: CaseStepAction?,
    /** Adding another document to the current step, or null when that isn't possible now */
    val repeatStep: CaseStepAction?,
    /** Whether staff can close a multi-step case by hand now */
    val canClose: Boolean,
)

data class CaseStepAction(
    val step: Int,
    val type: ChildDocumentType,
    val documentShortName: String,
    val templates: List<CaseStepTemplate>,
)

data class CaseStepTemplate(val id: DocumentTemplateId, val name: String)

data class ChildDocumentCaseRequest(val templateId: DocumentTemplateId)

data class CaseRow(
    val id: CaseProcessId,
    val caseIdentifier: String,
    val childId: ChildId,
    val documentProcessId: DocumentProcessId?,
    val processName: String?,
    val state: CaseProcessState,
    @Json val documents: List<CaseDocument>,
)

data class CaseDocument(
    val id: ChildDocumentId,
    val step: Int,
    val type: ChildDocumentType,
    val status: DocumentStatus,
)

data class ProcessStepTemplate(
    val stepId: DocumentProcessStepId,
    val templateId: DocumentTemplateId,
    val name: String,
    val validToday: Boolean,
)

private fun Database.Read.getChildDocumentCaseRows(where: PredicateSql): List<CaseRow> =
    createQuery {
        sql(
            """
SELECT
    cp.id,
    cp.case_identifier,
    first_document.child_id,
    cp.document_process_id,
    dp.name AS process_name,
    last_state.state,
    (
        SELECT jsonb_agg(jsonb_build_object(
            'id', cd.id,
            'step', coalesce((SELECT s.step_number FROM document_process_step s WHERE s.id = dt.process_step_id), 1),
            'type', cd.type,
            'status', cd.status
        ) ORDER BY cd.created_at)
        FROM child_document cd
        JOIN document_template dt ON dt.id = cd.template_id
        WHERE cd.process_id = cp.id
    ) AS documents
FROM case_process cp
JOIN LATERAL (
    SELECT cd.child_id FROM child_document cd WHERE cd.process_id = cp.id ORDER BY cd.created_at LIMIT 1
) first_document ON TRUE
JOIN LATERAL (
    SELECT h.state
    FROM case_process_history h
    WHERE h.process_id = cp.id
    ORDER BY h.row_index DESC
    LIMIT 1
) last_state ON TRUE
LEFT JOIN document_process dp ON dp.id = cp.document_process_id
WHERE ${predicate(where)}
ORDER BY cp.created_at DESC
""",
        )
    }
    .toList()

fun Database.Read.getProcessStepTemplates(
    processIds: Collection<DocumentProcessId>,
    today: LocalDate,
): List<ProcessStepTemplate> = createQuery {
    sql(
        """
SELECT
    dt.process_step_id AS step_id,
    dt.id AS template_id,
    dt.name,
    dt.published AND dt.validity @> ${bind(today)} AS valid_today
FROM document_template dt
WHERE dt.process_id = ANY(${bind(processIds)})
ORDER BY dt.name
""",
    )
}
    .toList()

/** Children among [childIds] that have an open case of the process */
fun Database.Read.getChildrenWithOpenCase(
    processId: DocumentProcessId,
    childIds: Collection<ChildId>,
): Set<ChildId> = createQuery {
    sql(
        """
SELECT DISTINCT cd.child_id
FROM case_process cp
JOIN child_document cd ON cd.process_id = cp.id
WHERE cp.document_process_id = ${bind(processId)}
  AND cd.child_id = ANY(${bind(childIds)})
  AND NOT EXISTS (
    SELECT FROM case_process_history h WHERE h.process_id = cp.id AND h.state = 'COMPLETED'
  )
""",
    )
}
    .toSet()

/**
 * Works out what staff can do now in a case. The current step is the latest step that has a
 * document. The next step can start once every document of the current step is completed, and until
 * then a step before the last one accepts more documents. A multi-step case can be closed by hand
 * until its last step starts, when none of its documents is a draft. An action needs a template
 * that is valid today.
 */
fun evaluateChildDocumentCase(
    case: CaseRow,
    steps: List<DocumentProcessStep>,
    stepTemplates: List<ProcessStepTemplate>,
): ChildDocumentCase {
    val stepsByNumber = steps.associateBy { it.stepNumber }
    val stepCount = steps.maxOfOrNull { it.stepNumber } ?: 1
    val closed = case.state == CaseProcessState.COMPLETED
    val currentStep = case.documents.maxOfOrNull { it.step } ?: 1
    val currentStepFinished =
        case.documents.none { it.step == currentStep && it.status != DocumentStatus.COMPLETED }

    fun actionFor(step: DocumentProcessStep): CaseStepAction? =
        stepTemplates
            .filter { it.stepId == step.id && it.validToday }
            .map { CaseStepTemplate(it.templateId, it.name) }
            .takeIf { it.isNotEmpty() }
            ?.let { templates ->
                CaseStepAction(
                    step = step.stepNumber,
                    type = step.type,
                    documentShortName = step.documentShortName,
                    templates = templates,
                )
            }

    val canAddDocuments = !closed && currentStepFinished
    val nextStep = stepsByNumber[currentStep + 1]?.takeIf { canAddDocuments }?.let(::actionFor)
    val repeatStep =
        stepsByNumber[currentStep]
            ?.takeIf { canAddDocuments && currentStep < stepCount }
            ?.let(::actionFor)
    val canClose =
        stepCount > 1 &&
            !closed &&
            case.documents.none { it.step == stepCount || it.status == DocumentStatus.DRAFT }

    return ChildDocumentCase(
        id = case.id,
        caseIdentifier = case.caseIdentifier,
        childId = case.childId,
        processId = case.documentProcessId,
        processName = case.processName,
        stepCount = stepCount,
        state = case.state,
        closed = closed,
        nextStep = nextStep,
        repeatStep = repeatStep,
        canClose = canClose,
    )
}

fun Database.Read.getChildDocumentCases(childIds: Collection<ChildId>, today: LocalDate) =
    evaluateCases(
        getChildDocumentCaseRows(
            PredicateSql { where("first_document.child_id = ANY(${bind(childIds)})") },
        ),
        today,
    )

fun Database.Read.getChildDocumentCase(id: CaseProcessId, today: LocalDate): ChildDocumentCase? =
    evaluateCases(getChildDocumentCaseRows(PredicateSql { where("cp.id = ${bind(id)}") }), today)
        .singleOrNull()

private fun Database.Read.evaluateCases(
    rows: List<CaseRow>,
    today: LocalDate,
): List<ChildDocumentCase> {
    val processIds = rows.mapNotNull { it.documentProcessId }.distinct()
    val steps = getDocumentProcesses(processIds).associate { it.id to it.steps }
    val stepTemplates = getProcessStepTemplates(processIds, today)
    return rows.map { row ->
        val processSteps = row.documentProcessId?.let { steps[it] } ?: emptyList()
        evaluateChildDocumentCase(
            row,
            processSteps,
            stepTemplates.filter { template -> processSteps.any { it.id == template.stepId } },
        )
    }
}

fun Database.Read.caseHasDocumentsAfterStep(caseId: CaseProcessId, step: Int): Boolean =
    createQuery {
        sql(
            """
SELECT EXISTS (
    SELECT FROM child_document cd
    JOIN document_template dt ON dt.id = cd.template_id
    JOIN document_process_step s ON s.id = dt.process_step_id
    WHERE cd.process_id = ${bind(caseId)} AND s.step_number > ${bind(step)}
)
""",
        )
    }
    .exactlyOne()
