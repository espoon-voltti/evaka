// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document.childdocument

import evaka.core.caseprocess.CaseProcessState
import evaka.core.document.ChildDocumentType
import evaka.core.document.DocumentPlacementInfo
import evaka.core.document.isTemplateApplicableToPlacement
import evaka.core.placement.PlacementType
import evaka.core.shared.CaseProcessId
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.DocumentProcessId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.db.Database
import evaka.core.shared.db.PredicateSql
import evaka.core.shared.domain.UiLanguage
import java.time.LocalDate
import org.jdbi.v3.json.Json

/**
 * A case of a child, opened by a document whose template belongs to a process. The case's documents
 * are listed with the child's other documents.
 */
data class ChildDocumentCase(
    val id: CaseProcessId,
    val caseIdentifier: String,
    val childId: ChildId,
    val processId: DocumentProcessId?,
    val processName: String?,
    val state: CaseProcessState,
    val closed: Boolean,
    /** Whether staff can close the case by hand now */
    val canClose: Boolean,
    /** Whether the case's process has a decision template or the case has a decision document */
    val canIncludeDecision: Boolean,
)

/** A process template that staff can create a document from now */
data class CaseDocumentTemplateOption(
    val templateId: DocumentTemplateId,
    val templateName: String,
    val type: ChildDocumentType,
    val processId: DocumentProcessId,
    val processName: String,
    /** The child's open case that the document joins, or null when the document opens a new case */
    val joinsCaseId: CaseProcessId?,
)

data class CaseRow(
    val id: CaseProcessId,
    val caseIdentifier: String,
    val childId: ChildId,
    val documentProcessId: DocumentProcessId?,
    val processName: String?,
    val state: CaseProcessState,
    val canIncludeDecision: Boolean,
    @Json val documents: List<CaseDocument>,
) {
    val closed: Boolean
        get() = state == CaseProcessState.COMPLETED

    val hasPrimaryDocument: Boolean
        get() = documents.any { it.casePrimary }

    val hasUnfinishedDocument: Boolean
        get() = documents.any { it.status != DocumentStatus.COMPLETED }

    /**
     * A document can join an open case until the primary document is added, and only when the case
     * has no unfinished document
     */
    val acceptsDocuments: Boolean
        get() = !closed && !hasPrimaryDocument && !hasUnfinishedDocument
}

data class CaseDocument(
    val id: ChildDocumentId,
    val status: DocumentStatus,
    val casePrimary: Boolean,
)

private val decisionTypes = ChildDocumentType.entries.filter { it.decision }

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
        EXISTS (
            SELECT FROM document_template dt
            WHERE dt.process_id = cp.document_process_id AND dt.type = ANY(${bind(decisionTypes)})
        ) OR EXISTS (
            SELECT FROM child_document cd
            WHERE cd.process_id = cp.id AND cd.type = ANY(${bind(decisionTypes)})
        )
    ) AS can_include_decision,
    (
        SELECT jsonb_agg(jsonb_build_object(
            'id', cd.id,
            'status', cd.status,
            'casePrimary', cd.case_primary
        ) ORDER BY cd.created_at)
        FROM child_document cd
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

private fun CaseRow.toChildDocumentCase() =
    ChildDocumentCase(
        id = id,
        caseIdentifier = caseIdentifier,
        childId = childId,
        processId = documentProcessId,
        processName = processName,
        state = state,
        closed = closed,
        // A case whose outcome isn't needed any more, for example because the family moved away
        canClose =
            !closed &&
                !hasPrimaryDocument &&
                documents.all { it.status == DocumentStatus.COMPLETED },
        canIncludeDecision = canIncludeDecision,
    )

fun Database.Read.getChildDocumentCases(childIds: Collection<ChildId>): List<ChildDocumentCase> =
    getChildDocumentCaseRows(
            PredicateSql { where("first_document.child_id = ANY(${bind(childIds)})") },
        )
        .map { it.toChildDocumentCase() }

fun Database.Read.getChildDocumentCase(id: CaseProcessId): ChildDocumentCase? =
    getChildDocumentCaseRows(PredicateSql { where("cp.id = ${bind(id)}") })
        .singleOrNull()
        ?.toChildDocumentCase()

private fun Database.Read.getOpenCaseRows(childId: ChildId): List<CaseRow> =
    getChildDocumentCaseRows(
            PredicateSql {
                where(
                    "first_document.child_id = ${bind(childId)} AND cp.document_process_id IS NOT NULL",
                )
            },
        )
        .filter { !it.closed }

/** The child's open case of the process. A child has at most one open case per process. */
fun Database.Read.getOpenChildDocumentCase(
    childId: ChildId,
    processId: DocumentProcessId,
): CaseRow? = getOpenCaseRows(childId).firstOrNull { it.documentProcessId == processId }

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
 * Serializes opening and joining the child's cases, so that a child never gets two open cases of a
 * process
 */
fun Database.Transaction.lockChildDocumentCases(childId: ChildId) {
    createUpdate { sql("SELECT FROM child WHERE id = ${bind(childId)} FOR NO KEY UPDATE") }
        .execute()
}

/**
 * Whether a new document of the type would be its case's primary document: no template of the
 * process that is valid on the date has a type of a lower rank
 */
fun Database.Read.isCasePrimaryType(
    processId: DocumentProcessId,
    type: ChildDocumentType,
    date: LocalDate,
): Boolean = createQuery {
    sql(
        """
SELECT DISTINCT dt.type
FROM document_template dt
WHERE dt.process_id = ${bind(processId)} AND dt.published AND dt.validity @> ${bind(date)}
""",
    )
}
    .toList<ChildDocumentType>()
    .none { it.casePrimaryRank < type.casePrimaryRank }

private data class ValidProcessTemplate(
    val id: DocumentTemplateId,
    val name: String,
    val type: ChildDocumentType,
    val processId: DocumentProcessId,
    val processName: String,
    val language: UiLanguage,
    val placementTypes: Set<PlacementType>,
)

private fun Database.Read.getValidProcessTemplates(date: LocalDate): List<ValidProcessTemplate> =
    createQuery {
        sql(
            """
SELECT dt.id, dt.name, dt.type, dp.id AS process_id, dp.name AS process_name, dp.language, dp.placement_types
FROM document_template dt
JOIN document_process dp ON dp.id = dt.process_id
WHERE dt.published AND dt.validity @> ${bind(date)}
ORDER BY dt.name
""",
        )
    }
    .toList()

/**
 * Process templates that staff can create a document from now. A document joins the child's open
 * case of its process when the case accepts documents. Without an open case, it opens a new case
 * when the template fits the child's placement.
 */
fun Database.Read.getCaseDocumentTemplateOptions(
    childId: ChildId,
    placement: DocumentPlacementInfo?,
    today: LocalDate,
): List<CaseDocumentTemplateOption> {
    val openCases = getOpenCaseRows(childId).associateBy { it.documentProcessId }
    return getValidProcessTemplates(today).mapNotNull { template ->
        val openCase = openCases[template.processId]
        val canCreate =
            if (openCase != null) openCase.acceptsDocuments
            else
                placement != null &&
                    isTemplateApplicableToPlacement(
                        template.type,
                        template.language,
                        template.placementTypes,
                        placement,
                        today,
                    )
        if (canCreate)
            CaseDocumentTemplateOption(
                templateId = template.id,
                templateName = template.name,
                type = template.type,
                processId = template.processId,
                processName = template.processName,
                joinsCaseId = openCase?.id,
            )
        else null
    }
}

/** Whether the document's case has documents that were added after it */
fun Database.Read.caseHasDocumentsCreatedAfter(documentId: ChildDocumentId): Boolean = createQuery {
    sql(
        """
SELECT EXISTS (
    SELECT FROM child_document later
    JOIN child_document cd ON cd.process_id = later.process_id
    WHERE cd.id = ${bind(documentId)} AND later.created_at > cd.created_at
)
""",
    )
}
    .exactlyOne()
