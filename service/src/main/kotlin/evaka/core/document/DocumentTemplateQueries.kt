// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document

import evaka.core.caseprocess.deleteOrphanedCaseProcesses
import evaka.core.placement.PlacementType
import evaka.core.shared.CaseProcessId
import evaka.core.shared.DocumentProcessId
import evaka.core.shared.DocumentProcessStepId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.db.Database
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.UiLanguage

/**
 * Selects a template with its effective settings: a process template takes them from its process, a
 * plain template has its own language and placement types and no case management.
 */
private const val templateColumns =
    """
    dt.id,
    dt.name,
    dt.type,
    coalesce(dp.placement_types, dt.placement_types) AS placement_types,
    coalesce(dp.language, dt.language) AS language,
    dt.confidential,
    dt.confidentiality_duration_years,
    dt.confidentiality_basis,
    dt.legal_basis,
    dt.validity,
    dt.published,
    dp.process_definition_number,
    dp.archive_duration_months,
    coalesce(dp.archive_externally, false) AS archive_externally,
    dp.id AS process_id,
    dp.name AS process_name,
    ds.id AS process_step_id,
    ds.step_number AS process_step,
    (SELECT max(s.step_number) FROM document_process_step s WHERE s.process_id = dt.process_id) AS process_step_count,
    ds.document_short_name AS process_document_short_name,
    dp.published AS process_published,
    dt.end_decision_when_unit_changes,
    dt.deletion_retention_days,
    dt.deletion_retention_basis,
    dt.content
"""

private data class TemplateProcessPlacement(
    val processStepId: DocumentProcessStepId?,
    val language: UiLanguage?,
    val placementTypes: Set<PlacementType>?,
)

private fun TemplateCaseHandling.toPlacement(): TemplateProcessPlacement =
    when (this) {
        is TemplateCaseHandling.NoCase -> TemplateProcessPlacement(null, language, placementTypes)
        is TemplateCaseHandling.InProcessStep -> TemplateProcessPlacement(stepId, null, null)
    }

fun Database.Transaction.insertTemplate(
    template: DocumentTemplateBasicsRequest,
    caseHandling: TemplateCaseHandling,
    content: DocumentTemplateContent = DocumentTemplateContent(sections = emptyList()),
): DocumentTemplateId {
    val placement = caseHandling.toPlacement()
    return createQuery {
        sql(
            """
INSERT INTO document_template (name, type, placement_types, language, process_id, process_step_id, confidential, confidentiality_duration_years, confidentiality_basis, legal_basis, validity, end_decision_when_unit_changes, deletion_retention_days, deletion_retention_basis, content)
VALUES (${bind(template.name)}, ${bind(template.type)}, ${bind(placement.placementTypes)}, ${bind(placement.language)}, (SELECT process_id FROM document_process_step WHERE id = ${bind(placement.processStepId)}), ${bind(placement.processStepId)}, ${bind(template.confidential)}, ${bind(template.confidentiality?.durationYears)}, ${bind(template.confidentiality?.basis)}, ${bind(template.legalBasis)}, ${bind(template.validity)}, ${bind(template.endDecisionWhenUnitChanges)}, ${bind(template.deletionRetentionDays)}, ${bind(template.deletionRetentionBasis)}, ${bind(content)}::jsonb)
RETURNING id
""",
        )
    }
        .exactlyOne<DocumentTemplateId>()
}

fun Database.Read.getTemplateContent(id: DocumentTemplateId): DocumentTemplateContent? =
    createQuery {
        sql("SELECT content FROM document_template WHERE id = ${bind(id)}")
    }
    .exactlyOneOrNull { jsonColumn<DocumentTemplateContent>("content") }

fun Database.Read.getTemplateSummaries(): List<DocumentTemplateSummary> {
    return createQuery {
        sql(
            """
SELECT
    dt.id,
    dt.name,
    dt.type,
    coalesce(dp.placement_types, dt.placement_types) AS placement_types,
    coalesce(dp.language, dt.language) AS language,
    dt.validity,
    dt.published,
    dp.id AS process_id,
    dp.name AS process_name,
    ds.id AS process_step_id,
    ds.step_number AS process_step,
    (SELECT max(s.step_number) FROM document_process_step s WHERE s.process_id = dt.process_id) AS process_step_count,
    ds.document_short_name AS process_document_short_name,
    dp.published AS process_published,
    (SELECT count(*) FROM child_document WHERE template_id = dt.id) AS document_count
FROM document_template dt
LEFT JOIN document_process dp ON dp.id = dt.process_id
LEFT JOIN document_process_step ds ON ds.id = dt.process_step_id
""",
        )
    }
        .toList<DocumentTemplateSummary>()
}

fun Database.Read.getTemplate(id: DocumentTemplateId): DocumentTemplate? {
    return createQuery {
        sql(
            """
SELECT $templateColumns
FROM document_template dt
LEFT JOIN document_process dp ON dp.id = dt.process_id
LEFT JOIN document_process_step ds ON ds.id = dt.process_step_id
WHERE dt.id = ${bind(id)}
""",
        )
    }
        .exactlyOneOrNull<DocumentTemplate>()
}

fun Database.Read.exportTemplate(id: DocumentTemplateId): ExportedDocumentTemplate? {
    return createQuery {
        sql(
            """
SELECT $templateColumns
FROM document_template dt
LEFT JOIN document_process dp ON dp.id = dt.process_id
LEFT JOIN document_process_step ds ON ds.id = dt.process_step_id
WHERE dt.id = ${bind(id)}
""",
        )
    }
        .exactlyOneOrNull<ExportedDocumentTemplate>()
}

fun Database.Transaction.updateDraftTemplateBasics(
    id: DocumentTemplateId,
    basics: DocumentTemplateBasicsRequest,
    caseHandling: TemplateCaseHandling,
) {
    val placement = caseHandling.toPlacement()
    createUpdate {
        sql(
            """
UPDATE document_template
SET
    name = ${bind(basics.name)},
    type = ${bind(basics.type)},
    placement_types = ${bind(placement.placementTypes)},
    language = ${bind(placement.language)},
    process_id = (SELECT process_id FROM document_process_step WHERE id = ${bind(placement.processStepId)}),
    process_step_id = ${bind(placement.processStepId)},
    confidential = ${bind(basics.confidential)},
    confidentiality_duration_years = ${bind(basics.confidentiality?.durationYears)},
    confidentiality_basis = ${bind(basics.confidentiality?.basis)},
    legal_basis = ${bind(basics.legalBasis)},
    validity = ${bind(basics.validity)},
    end_decision_when_unit_changes = ${bind(basics.endDecisionWhenUnitChanges)},
    deletion_retention_days = ${bind(basics.deletionRetentionDays)},
    deletion_retention_basis = ${bind(basics.deletionRetentionBasis)}
WHERE id = ${bind(id)} AND published = false
""",
        )
    }
        .updateExactlyOne()
}

fun Database.Transaction.updateDraftTemplateContent(
    id: DocumentTemplateId,
    content: DocumentTemplateContent,
) {
    createUpdate {
        sql(
            """
                UPDATE document_template
                SET content = ${bind(content)}
                WHERE id = ${bind(id)} AND published = false
                """,
        )
    }
        .updateExactlyOne()
}

fun Database.Transaction.updateTemplateValidity(id: DocumentTemplateId, validity: DateRange) {
    createUpdate {
        sql(
            """
                UPDATE document_template
                SET validity = ${bind(validity)}
                WHERE id = ${bind(id)}
                """,
        )
    }
        .updateExactlyOne()
}

fun Database.Transaction.publishTemplate(id: DocumentTemplateId) {
    createUpdate {
        sql(
            """
                UPDATE document_template
                SET published = true
                WHERE id = ${bind(id)}
                """,
        )
    }
        .updateExactlyOne()
}

// not for production use
fun Database.Transaction.forceUnpublishTemplate(id: DocumentTemplateId) {
    // The child_document delete trigger prevents deleting unarchived documents of processes that
    // require external archiving, so the flag is turned off for the duration of the deletion
    val processToToggle = createQuery {
        sql(
            """
            SELECT dp.id
            FROM document_template dt
            JOIN document_process dp ON dp.id = dt.process_id
            WHERE dt.id = ${bind(id)}
            AND dp.archive_externally = true
            AND EXISTS(SELECT 1 FROM child_document cd WHERE cd.template_id = dt.id)
        """,
        )
    }
        .exactlyOneOrNull<DocumentProcessId>()

    if (processToToggle != null) {
        createUpdate {
            sql(
                "UPDATE document_process SET archive_externally = false WHERE id = ${bind(processToToggle)}",
            )
        }
            .updateExactlyOne()
    }

    // a case process may hold documents of several templates, so the survivors must keep theirs
    val affectedProcessIds = createQuery {
        sql(
            """
            SELECT DISTINCT process_id FROM child_document
            WHERE template_id = ${bind(id)} AND process_id IS NOT NULL
            """,
        )
    }
        .toList<CaseProcessId>()

    execute {
        sql(
            """
        WITH documents_to_delete AS (
            SELECT id, process_id, decision_id FROM child_document
            WHERE template_id = ${bind(id)}
            FOR UPDATE
        ), delete_published_versions AS (
            DELETE FROM child_document_published_version cdpv
            WHERE cdpv.child_document_id IN (SELECT d2d.id FROM documents_to_delete d2d)
        ), delete_reads AS (
            DELETE FROM child_document_read cdr
            WHERE cdr.document_id IN (SELECT d2d.id FROM documents_to_delete d2d)
        ), delete_sfi_messages AS (
            DELETE FROM sfi_message sm
            WHERE sm.document_id IN (SELECT d2d.id FROM documents_to_delete d2d)
        ), delete_documents AS (
            DELETE FROM child_document cd WHERE cd.id IN (SELECT d2d.id FROM documents_to_delete d2d)
        ), delete_decisions AS (
            DELETE FROM child_document_decision cdd WHERE cdd.id IN (SELECT d2d.decision_id FROM documents_to_delete d2d)
        )
        UPDATE document_template
        SET published = false
        WHERE id = ${bind(id)}
    """,
        )
    }

    deleteOrphanedCaseProcesses(affectedProcessIds)

    if (processToToggle != null) {
        createUpdate {
            sql(
                "UPDATE document_process SET archive_externally = true WHERE id = ${bind(processToToggle)}",
            )
        }
            .updateExactlyOne()
    }
}

fun Database.Read.templateHasDocuments(id: DocumentTemplateId): Boolean = createQuery {
    sql("SELECT EXISTS (SELECT 1 FROM child_document WHERE template_id = ${bind(id)})")
}
    .exactlyOne<Boolean>()

fun Database.Transaction.deleteUnusedTemplate(id: DocumentTemplateId) {
    createUpdate {
        sql(
            """
                DELETE FROM document_template
                WHERE id = ${bind(id)}
                  AND NOT EXISTS (SELECT 1 FROM child_document WHERE template_id = ${bind(id)})
                """,
        )
    }
        .updateExactlyOne()
}
