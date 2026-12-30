// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document.childdocument

import evaka.core.document.ChildDocumentType
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildDocumentPublishedVersionId
import evaka.core.shared.EvakaUserId
import evaka.core.shared.db.Database
import evaka.core.shared.domain.HelsinkiDateTime

/**
 * Another document of the child attached to a document. The attachment is a published version of
 * the attached document: while the document can be edited, it is the latest published version, and
 * when the document is published, the version is fixed for that published version.
 */
data class ChildDocumentAttachment(
    val attachedDocumentId: ChildDocumentId,
    val versionId: ChildDocumentPublishedVersionId,
    val versionNumber: Int,
    val publishedAt: HelsinkiDateTime,
    val templateName: String,
    val type: ChildDocumentType,
    val pdfAvailable: Boolean,
    /**
     * Whether the attached document has been edited after the version was published. Only the
     * attachments of a document that can still be edited follow the edits, when the attached
     * document is published again, so the others always have false.
     */
    val attachedDocumentHasUnpublishedChanges: Boolean,
)

data class ChildDocumentAttachmentWithPermission(
    val data: ChildDocumentAttachment,
    /** Whether the user can download the attachment, which needs access to the attached document */
    val canDownload: Boolean,
)

/** A document of the child that can be attached to a document */
data class ChildDocumentAttachmentCandidate(
    val id: ChildDocumentId,
    val templateName: String,
    val type: ChildDocumentType,
    val publishedAt: HelsinkiDateTime,
    val hasUnpublishedChanges: Boolean,
)

private val employeeEditableStatuses = DocumentStatus.entries.filter { it.employeeEditable }

private fun latestPublishedVersion(document: String) =
    """
SELECT v.id, v.version_number, v.created_at, v.document_key, v.published_content
FROM child_document_published_version v
WHERE v.child_document_id = $document
ORDER BY v.version_number DESC
LIMIT 1
"""

/**
 * The attachments of the documents, as the employees see them. A document that can be edited has
 * its attachment list, each with the attached document's latest published version. Other documents
 * have the attachments of their latest published version.
 */
fun Database.Read.getChildDocumentAttachments(
    documentIds: Collection<ChildDocumentId>,
): Map<ChildDocumentId, List<ChildDocumentAttachment>> = createQuery {
    sql(
        """
SELECT
    cd.id AS document_id,
    attached.id AS attached_document_id,
    v.id AS version_id,
    v.version_number,
    v.created_at AS published_at,
    dt.name AS template_name,
    attached.type,
    v.document_key IS NOT NULL AS pdf_available,
    (cd.status = ANY(${bind(employeeEditableStatuses)}) AND attached.content <> v.published_content) AS attached_document_has_unpublished_changes
FROM child_document cd
JOIN LATERAL (
    SELECT latest.id
    FROM child_document_attachment a
    JOIN LATERAL (${latestPublishedVersion("a.attached_document_id")}) latest ON TRUE
    WHERE a.document_id = cd.id AND cd.status = ANY(${bind(employeeEditableStatuses)})
    UNION ALL
    SELECT pa.attached_version_id
    FROM LATERAL (${latestPublishedVersion("cd.id")}) host_version
    JOIN child_document_published_version_attachment pa ON pa.published_version_id = host_version.id
    WHERE NOT cd.status = ANY(${bind(employeeEditableStatuses)})
) attachment ON TRUE
JOIN child_document_published_version v ON v.id = attachment.id
JOIN child_document attached ON attached.id = v.child_document_id
JOIN document_template dt ON dt.id = attached.template_id
WHERE cd.id = ANY(${bind(documentIds)})
ORDER BY attached.created_at
""",
    )
}
    .toList { column<ChildDocumentId>("document_id") to row<ChildDocumentAttachment>() }
    .groupBy({ it.first }, { it.second })

fun Database.Read.getChildDocumentAttachments(
    documentId: ChildDocumentId,
): List<ChildDocumentAttachment> =
    getChildDocumentAttachments(listOf(documentId))[documentId].orEmpty()

/**
 * The child's published documents from cases other than the document's own, which aren't attached
 * to it yet. Documents outside cases are unofficial, so they can't be attached. A document that
 * already has this document attached can't be attached to it, so that the attached documents never
 * keep each other from being deleted.
 */
fun Database.Read.getChildDocumentAttachmentCandidates(
    documentId: ChildDocumentId,
): List<ChildDocumentAttachmentCandidate> = createQuery {
    sql(
        """
SELECT
    candidate.id,
    dt.name AS template_name,
    candidate.type,
    latest.created_at AS published_at,
    candidate.content <> latest.published_content AS has_unpublished_changes
FROM child_document cd
JOIN child_document candidate ON candidate.child_id = cd.child_id
    AND candidate.id <> cd.id
    AND candidate.process_id IS NOT NULL
    AND candidate.process_id IS DISTINCT FROM cd.process_id
JOIN document_template dt ON dt.id = candidate.template_id
JOIN LATERAL (${latestPublishedVersion("candidate.id")}) latest ON TRUE
WHERE cd.id = ${bind(documentId)}
  AND NOT EXISTS (
    SELECT FROM child_document_attachment a
    WHERE a.document_id = cd.id AND a.attached_document_id = candidate.id
  )
  AND NOT EXISTS (
    SELECT FROM child_document_attachment a
    WHERE a.document_id = candidate.id AND a.attached_document_id = cd.id
  )
  AND NOT EXISTS (
    SELECT FROM child_document_published_version candidate_version
    JOIN child_document_published_version_attachment pa ON pa.published_version_id = candidate_version.id
    JOIN child_document_published_version attached_version ON attached_version.id = pa.attached_version_id
    WHERE candidate_version.child_document_id = candidate.id AND attached_version.child_document_id = cd.id
  )
ORDER BY latest.created_at DESC
""",
    )
}
    .toList()

fun Database.Transaction.insertChildDocumentAttachment(
    documentId: ChildDocumentId,
    attachedDocumentId: ChildDocumentId,
    now: HelsinkiDateTime,
    userId: EvakaUserId,
) {
    execute {
        sql(
            """
INSERT INTO child_document_attachment (created_at, created_by, document_id, attached_document_id)
VALUES (${bind(now)}, ${bind(userId)}, ${bind(documentId)}, ${bind(attachedDocumentId)})
""",
        )
    }
}

fun Database.Transaction.deleteChildDocumentAttachment(
    documentId: ChildDocumentId,
    attachedDocumentId: ChildDocumentId,
) {
    createUpdate {
        sql(
            """
DELETE FROM child_document_attachment
WHERE document_id = ${bind(documentId)} AND attached_document_id = ${bind(attachedDocumentId)}
""",
        )
    }
        .updateExactlyOne()
}

/**
 * Fixes the attachments of the published version: each attachment of the document's attachment list
 * becomes the attached document's latest published version
 */
fun Database.Transaction.insertPublishedVersionAttachments(
    documentId: ChildDocumentId,
    versionNumber: Int,
) {
    execute {
        sql(
            """
INSERT INTO child_document_published_version_attachment (published_version_id, attached_version_id)
SELECT published.id, latest.id
FROM child_document_published_version published
JOIN child_document_attachment a ON a.document_id = published.child_document_id
JOIN LATERAL (${latestPublishedVersion("a.attached_document_id")}) latest ON TRUE
WHERE published.child_document_id = ${bind(documentId)} AND published.version_number = ${bind(versionNumber)}
""",
        )
    }
}

/**
 * An SQL condition: publishing the document now would give it other attachments than its latest
 * published version has
 */
fun attachmentsChangedSincePublished(document: String, latestVersionId: String) =
    """
ARRAY(
    SELECT latest.id
    FROM child_document_attachment a
    JOIN LATERAL (${latestPublishedVersion("a.attached_document_id")}) latest ON TRUE
    WHERE a.document_id = $document
    ORDER BY latest.id
) IS DISTINCT FROM ARRAY(
    SELECT pa.attached_version_id
    FROM child_document_published_version_attachment pa
    WHERE pa.published_version_id = $latestVersionId
    ORDER BY pa.attached_version_id
)
"""

/** Whether the document is attached to another document, or to a published version of one */
fun Database.Read.isAttachedToOtherDocument(documentId: ChildDocumentId): Boolean = createQuery {
    sql(
        """
SELECT EXISTS (
    SELECT FROM child_document_attachment WHERE attached_document_id = ${bind(documentId)}
) OR EXISTS (
    SELECT FROM child_document_published_version v
    JOIN child_document_published_version_attachment pa ON pa.attached_version_id = v.id
    WHERE v.child_document_id = ${bind(documentId)}
)
""",
    )
}
    .exactlyOne()

/** Deletes the attachments of the documents and of their published versions */
fun Database.Transaction.deleteAttachmentsOfChildDocuments(
    documentIds: Collection<ChildDocumentId>,
) {
    execute {
        sql(
            "DELETE FROM child_document_attachment WHERE document_id = ANY(${bind(documentIds)})",
        )
    }
    execute {
        sql(
            """
DELETE FROM child_document_published_version_attachment pa
USING child_document_published_version v
WHERE v.id = pa.published_version_id AND v.child_document_id = ANY(${bind(documentIds)})
""",
        )
    }
}

/** A file attached to a published version, to deliver with it */
data class PublishedVersionAttachmentFile(val templateName: String, val documentKey: String?)

fun Database.Read.getPublishedVersionAttachmentFiles(
    documentId: ChildDocumentId,
    versionNumber: Int,
): List<PublishedVersionAttachmentFile> = createQuery {
    sql(
        """
SELECT dt.name AS template_name, attached_version.document_key
FROM child_document_published_version published
JOIN child_document_published_version_attachment pa ON pa.published_version_id = published.id
JOIN child_document_published_version attached_version ON attached_version.id = pa.attached_version_id
JOIN child_document attached ON attached.id = attached_version.child_document_id
JOIN document_template dt ON dt.id = attached.template_id
WHERE published.child_document_id = ${bind(documentId)} AND published.version_number = ${bind(versionNumber)}
ORDER BY attached.created_at
""",
    )
}
    .toList()

/** An attachment of the latest published version of a document, as citizens see it */
data class ChildDocumentCitizenAttachment(
    val versionId: ChildDocumentPublishedVersionId,
    val attachedDocumentId: ChildDocumentId,
    val versionNumber: Int,
    val templateName: String,
    val publishedAt: HelsinkiDateTime,
)

fun Database.Read.getChildDocumentCitizenAttachments(
    documentId: ChildDocumentId,
): List<ChildDocumentCitizenAttachment> = createQuery {
    sql(
        """
SELECT
    v.id AS version_id,
    attached.id AS attached_document_id,
    v.version_number,
    dt.name AS template_name,
    v.created_at AS published_at
FROM (${latestPublishedVersion("${bind(documentId)}")}) published
JOIN child_document_published_version_attachment pa ON pa.published_version_id = published.id
JOIN child_document_published_version v ON v.id = pa.attached_version_id
JOIN child_document attached ON attached.id = v.child_document_id
JOIN document_template dt ON dt.id = attached.template_id
ORDER BY attached.created_at
""",
    )
}
    .toList()
