// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document

import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.db.Database
import evaka.core.shared.domain.DateRange

fun Database.Transaction.insertTemplate(template: DocumentTemplateBasicsRequest): DocumentTemplate {
    return createQuery {
        sql(
            """
INSERT INTO document_template (name, type, placement_types,  language, confidential, confidentiality_duration_years, confidentiality_basis, legal_basis, validity, process_definition_number, archive_duration_months, archive_externally, enivel_push, end_decision_when_unit_changes, deletion_retention_days, deletion_retention_basis, content)
VALUES (${bind(template.name)}, ${bind(template.type)}, ${bind(template.placementTypes)}, ${bind(template.language)}, ${bind(template.confidentiality != null)}, ${bind(template.confidentiality?.durationYears)}, ${bind(template.confidentiality?.basis)}, ${bind(template.legalBasis)}, ${bind(template.validity)}, ${bind(template.processDefinitionNumber)}, ${bind(template.archiveDurationMonths)}, ${bind(template.archiveExternally)}, false, ${bind(template.endDecisionWhenUnitChanges)}, ${bind(template.deletionRetentionDays)}, ${bind(template.deletionRetentionBasis)}, ${bind(DocumentTemplateContent(sections = emptyList()))}::jsonb)
RETURNING *
""",
        )
    }
        .exactlyOne<DocumentTemplate>()
}

fun Database.Transaction.importTemplate(template: ExportedDocumentTemplate): DocumentTemplate =
    createQuery {
        sql(
            """
INSERT INTO document_template (name, type, placement_types, language, confidential, confidentiality_duration_years, confidentiality_basis, legal_basis, validity, process_definition_number, archive_duration_months, archive_externally, enivel_push, end_decision_when_unit_changes, deletion_retention_days, deletion_retention_basis, content)
VALUES (${bind(template.name)}, ${bind(template.type)}, ${bind(template.placementTypes)}, ${bind(template.language)}, ${bind(template.confidentiality != null)}, ${bind(template.confidentiality?.durationYears)}, ${bind(template.confidentiality?.basis)}, ${bind(template.legalBasis)}, ${bind(template.validity)}, ${bind(template.processDefinitionNumber)}, ${bind(template.archiveDurationMonths)}, ${bind(template.archiveExternally)}, false, ${bind(template.endDecisionWhenUnitChanges)}, ${bind(template.deletionRetentionDays)}, ${bind(template.deletionRetentionBasis)}, ${bind(template.content)})
RETURNING *
""",
        )
    }
    .exactlyOne<DocumentTemplate>()

fun Database.Transaction.duplicateTemplate(
    id: DocumentTemplateId,
    template: DocumentTemplateBasicsRequest,
): DocumentTemplate {
    return createQuery {
        sql(
            """
INSERT INTO document_template (name, type, placement_types, language, confidential, confidentiality_duration_years, confidentiality_basis, legal_basis, validity, process_definition_number, archive_duration_months, archive_externally, enivel_push, end_decision_when_unit_changes, deletion_retention_days, deletion_retention_basis, content)
SELECT ${bind(template.name)}, ${bind(template.type)}, ${bind(template.placementTypes)}, ${bind(template.language)}, ${bind(template.confidentiality != null)}, ${bind(template.confidentiality?.durationYears)}, ${bind(template.confidentiality?.basis)}, ${bind(template.legalBasis)}, ${bind(template.validity)}, ${bind(template.processDefinitionNumber)}, ${bind(template.archiveDurationMonths)}, ${bind(template.archiveExternally)}, false, ${bind(template.endDecisionWhenUnitChanges)}, ${bind(template.deletionRetentionDays)}, ${bind(template.deletionRetentionBasis)}, content FROM document_template WHERE id = ${bind(id)}
RETURNING *
""",
        )
    }
        .exactlyOne<DocumentTemplate>()
}

fun Database.Read.getTemplateSummaries(): List<DocumentTemplateSummary> {
    return createQuery {
        sql(
            """
                SELECT
                    id,
                    name,
                    type,
                    placement_types,
                    language,
                    validity,
                    published,
                    (SELECT count(*) FROM child_document WHERE template_id = dt.id) AS document_count
                FROM document_template dt
                """,
        )
    }
        .toList<DocumentTemplateSummary>()
}

fun Database.Read.getTemplate(id: DocumentTemplateId): DocumentTemplate? {
    return createQuery {
        sql(
            """
                SELECT *
                FROM document_template WHERE id = ${bind(id)}
                """,
        )
    }
        .exactlyOneOrNull<DocumentTemplate>()
}

fun Database.Read.exportTemplate(id: DocumentTemplateId): ExportedDocumentTemplate? {
    return createQuery {
        sql(
            """
                SELECT *
                FROM document_template WHERE id = ${bind(id)}
                """,
        )
    }
        .exactlyOneOrNull<ExportedDocumentTemplate>()
}

fun Database.Transaction.updateDraftTemplateBasics(
    id: DocumentTemplateId,
    basics: DocumentTemplateBasicsRequest,
) {
    createUpdate {
        sql(
            """
                UPDATE document_template
                SET
                    name = ${bind(basics.name)},
                    type = ${bind(basics.type)},
                    placement_types = ${bind(basics.placementTypes)},
                    language = ${bind(basics.language)},
                    confidential = ${bind(basics.confidentiality != null)},
                    confidentiality_duration_years = ${bind(basics.confidentiality?.durationYears)},
                    confidentiality_basis = ${bind(basics.confidentiality?.basis)},
                    legal_basis = ${bind(basics.legalBasis)},
                    validity = ${bind(basics.validity)},
                    process_definition_number = ${bind(basics.processDefinitionNumber)},
                    archive_duration_months = ${bind(basics.archiveDurationMonths)},
                    archive_externally = ${bind(basics.archiveExternally)},
                    enivel_push = enivel_push AND NOT ${bind(basics.type.decision)},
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

fun Database.Transaction.updateTemplateEnivelPush(id: DocumentTemplateId, enabled: Boolean) {
    createUpdate {
        sql(
            """
                UPDATE document_template
                SET enivel_push = ${bind(enabled)}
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
    // Check if template has archive_externally=true AND has child documents
    val shouldToggleArchiveFlag =
        createQuery {
            sql(
                """
            SELECT dt.archive_externally 
            FROM document_template dt 
            WHERE dt.id = ${bind(id)} 
            AND dt.archive_externally = true 
            AND EXISTS(SELECT 1 FROM child_document cd WHERE cd.template_id = dt.id)
        """,
            )
        }
            .exactlyOneOrNull<Boolean>() ?: false

    // Temporarily set archive_externally to false to bypass the deletion child_document delete
    // trigger that prevent's deletion
    if (shouldToggleArchiveFlag) {
        createUpdate {
            sql(
                """
                UPDATE document_template
                SET archive_externally = false
                WHERE id = ${bind(id)}
                """,
            )
        }
            .updateExactlyOne()
    }

    execute {
        sql(
            """
        WITH documents_to_delete AS (
            SELECT id, process_id, decision_id FROM child_document
            WHERE template_id = ${bind(id)}
            FOR UPDATE
        ), delete_processes AS (
            DELETE FROM case_process ap
            WHERE ap.id IN (SELECT d2d.process_id FROM documents_to_delete d2d)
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

    // Finally, restore the archive_externally flag if we changed it
    if (shouldToggleArchiveFlag) {
        createUpdate {
            sql(
                """
                UPDATE document_template
                SET archive_externally = true
                WHERE id = ${bind(id)}
                """,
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
