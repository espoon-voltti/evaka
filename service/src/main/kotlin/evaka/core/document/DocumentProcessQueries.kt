// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document

import evaka.core.shared.DocumentProcessId
import evaka.core.shared.DocumentProcessStepId
import evaka.core.shared.db.Database
import evaka.core.shared.db.PredicateSql
import java.time.LocalDate

private fun Database.Read.getDocumentProcesses(where: PredicateSql): List<DocumentProcess> =
    createQuery {
        sql(
            """
SELECT
    dp.id, dp.name, dp.language, dp.process_definition_number, dp.archive_duration_months,
    dp.placement_types, dp.archive_externally, dp.published,
    (
        SELECT coalesce(jsonb_agg(jsonb_build_object(
            'id', s.id,
            'stepNumber', s.step_number,
            'type', s.type,
            'documentShortName', s.document_short_name
        ) ORDER BY s.step_number), '[]'::jsonb)
        FROM document_process_step s
        WHERE s.process_id = dp.id
    ) AS steps
FROM document_process dp
WHERE ${predicate(where)}
""",
        )
    }
    .toList()

fun Database.Read.getDocumentProcesses(): List<DocumentProcess> =
    getDocumentProcesses(PredicateSql.alwaysTrue())

fun Database.Read.getDocumentProcesses(ids: Collection<DocumentProcessId>): List<DocumentProcess> =
    getDocumentProcesses(PredicateSql { where("dp.id = ANY(${bind(ids)})") })

fun Database.Read.getDocumentProcess(id: DocumentProcessId): DocumentProcess? =
    getDocumentProcesses(PredicateSql { where("dp.id = ${bind(id)}") }).singleOrNull()

fun Database.Read.getDocumentProcessByStepId(stepId: DocumentProcessStepId): DocumentProcess? =
    getDocumentProcesses(
            PredicateSql {
                where(
                    "dp.id = (SELECT process_id FROM document_process_step WHERE id = ${bind(stepId)})",
                )
            },
        )
        .singleOrNull()

fun Database.Transaction.insertDocumentProcess(
    request: DocumentProcessRequest,
    published: Boolean,
): DocumentProcessId = createQuery {
    sql(
        """
INSERT INTO document_process (name, language, process_definition_number, archive_duration_months, placement_types, archive_externally, published)
VALUES (${bind(request.name)}, ${bind(request.language)}, ${bind(request.processDefinitionNumber.trim())}, ${bind(request.archiveDurationMonths)}, ${bind(request.placementTypes)}, ${bind(request.archiveExternally)}, ${bind(published)})
RETURNING id
""",
    )
}
    .exactlyOne()

fun Database.Transaction.updateDocumentProcess(
    id: DocumentProcessId,
    request: DocumentProcessRequest,
) {
    createUpdate {
        sql(
            """
UPDATE document_process
SET
    name = ${bind(request.name)},
    language = ${bind(request.language)},
    process_definition_number = ${bind(request.processDefinitionNumber.trim())},
    archive_duration_months = ${bind(request.archiveDurationMonths)},
    placement_types = ${bind(request.placementTypes)},
    archive_externally = ${bind(request.archiveExternally)}
WHERE id = ${bind(id)}
""",
        )
    }
        .updateExactlyOne()
}

fun Database.Transaction.publishDocumentProcess(id: DocumentProcessId) {
    createUpdate { sql("UPDATE document_process SET published = TRUE WHERE id = ${bind(id)}") }
        .updateExactlyOne()
}

fun Database.Read.documentProcessHasTemplates(id: DocumentProcessId): Boolean = createQuery {
    sql("SELECT EXISTS (SELECT FROM document_template WHERE process_id = ${bind(id)})")
}
    .exactlyOne()

fun Database.Read.documentProcessHasPublishedTemplates(id: DocumentProcessId): Boolean =
    createQuery {
        sql(
            "SELECT EXISTS (SELECT FROM document_template WHERE process_id = ${bind(id)} AND published)",
        )
    }
    .exactlyOne()

fun Database.Transaction.deleteDocumentProcess(id: DocumentProcessId) {
    execute { sql("DELETE FROM document_process_step WHERE process_id = ${bind(id)}") }
    createUpdate { sql("DELETE FROM document_process WHERE id = ${bind(id)}") }.updateExactlyOne()
}

fun Database.Read.stepHasTemplates(stepId: DocumentProcessStepId): Boolean = createQuery {
    sql("SELECT EXISTS (SELECT FROM document_template WHERE process_step_id = ${bind(stepId)})")
}
    .exactlyOne()

fun Database.Transaction.insertDocumentProcessStep(
    processId: DocumentProcessId,
    request: DocumentProcessStepRequest,
): DocumentProcessStepId = createQuery {
    sql(
        """
INSERT INTO document_process_step (process_id, step_number, type, document_short_name)
VALUES (
    ${bind(processId)},
    coalesce((SELECT max(step_number) FROM document_process_step WHERE process_id = ${bind(processId)}), 0) + 1,
    ${bind(request.type)},
    ${bind(request.documentShortName.trim())}
)
RETURNING id
""",
    )
}
    .exactlyOne()

fun Database.Transaction.updateDocumentProcessStep(
    stepId: DocumentProcessStepId,
    request: DocumentProcessStepRequest,
) {
    createUpdate {
        sql(
            """
UPDATE document_process_step
SET type = ${bind(request.type)}, document_short_name = ${bind(request.documentShortName.trim())}
WHERE id = ${bind(stepId)}
""",
        )
    }
        .updateExactlyOne()
}

fun Database.Transaction.deleteDocumentProcessStep(stepId: DocumentProcessStepId) {
    createUpdate { sql("DELETE FROM document_process_step WHERE id = ${bind(stepId)}") }
        .updateExactlyOne()
}

/**
 * Processes that accept new cases on the date: published, and every step has a published template
 * that is valid on the date. A process has no validity of its own.
 */
fun Database.Read.getDocumentProcessIdsAcceptingNewCases(date: LocalDate): Set<DocumentProcessId> =
    createQuery {
        sql(
            """
SELECT dp.id
FROM document_process dp
WHERE dp.published
  AND EXISTS (SELECT FROM document_process_step s WHERE s.process_id = dp.id)
  AND NOT EXISTS (
    SELECT FROM document_process_step s
    WHERE s.process_id = dp.id
      AND NOT EXISTS (
        SELECT FROM document_template t
        WHERE t.process_step_id = s.id AND t.published AND t.validity @> ${bind(date)}
      )
  )
""",
        )
    }
    .toSet()
