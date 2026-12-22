// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document

import evaka.core.shared.DocumentProcessId
import evaka.core.shared.db.Database
import evaka.core.shared.db.PredicateSql

private fun Database.Read.getDocumentProcesses(where: PredicateSql): List<DocumentProcess> =
    createQuery {
        sql(
            """
SELECT
    dp.id, dp.name, dp.language, dp.process_definition_number, dp.archive_duration_months,
    dp.placement_types, dp.archive_externally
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

fun Database.Transaction.insertDocumentProcess(
    request: DocumentProcessRequest,
): DocumentProcessId = createQuery {
    sql(
        """
INSERT INTO document_process (name, language, process_definition_number, archive_duration_months, placement_types, archive_externally)
VALUES (${bind(request.name)}, ${bind(request.language)}, ${bind(request.processDefinitionNumber.trim())}, ${bind(request.archiveDurationMonths)}, ${bind(request.placementTypes)}, ${bind(request.archiveExternally)})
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
    createUpdate { sql("DELETE FROM document_process WHERE id = ${bind(id)}") }.updateExactlyOne()
}
