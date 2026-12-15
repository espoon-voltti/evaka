// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.enivel

import evaka.core.EnivelEnv
import evaka.core.Sensitive
import evaka.core.identity.isValidSSN
import evaka.core.s3.DocumentKey
import evaka.core.s3.DocumentService
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.async.AsyncJob
import evaka.core.shared.async.AsyncJobRunner
import evaka.core.shared.async.AsyncJobType
import evaka.core.shared.async.removeUnclaimedJobs
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.HelsinkiDateTime
import fi.espoo.voltti.logging.loggers.info
import fi.espoo.voltti.logging.loggers.warn
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import tools.jackson.databind.json.JsonMapper

private val logger = KotlinLogging.logger {}

private const val KNOWN_CHILDREN_BATCH_SIZE = 1000
private const val MAX_PDF_BYTES = 20 * 1024 * 1024
private const val MAX_TITLE_LENGTH = 500

@Service
class EnivelService(
    private val asyncJobRunner: AsyncJobRunner<AsyncJob>,
    env: EnivelEnv?,
    jsonMapper: JsonMapper,
    private val documentClient: DocumentService,
) {
    private val client: EnivelClient? = env?.let { EnivelHttpClient(it, jsonMapper) }

    init {
        asyncJobRunner.registerHandler { db, clock, _: AsyncJob.PlanEnivelPush ->
            planPush(db, clock)
        }
        asyncJobRunner.registerHandler(::pushChild)
    }

    /** Plans a push job for every candidate child that eNivel knows. Does nothing if disabled. */
    fun planPush(db: Database.Connection, clock: EvakaClock) {
        if (client == null) {
            logger.info(mapOf("eventCode" to "ENIVEL_PUSH_NOT_ENABLED")) {
                "The eNivel integration is not enabled, nothing to push"
            }
            return
        }
        planEnivelPush(db, clock, client, asyncJobRunner)
    }

    fun pushChild(db: Database.Connection, clock: EvakaClock, job: AsyncJob.PushChildToEnivel) {
        if (client == null) error("Cannot push to eNivel: EnivelEnv is not configured")
        pushChildToEnivel(db, clock, client, documentClient, job.childId)
    }
}

fun planEnivelPush(
    db: Database.Connection,
    clock: EvakaClock,
    client: EnivelClient,
    asyncJobRunner: AsyncJobRunner<AsyncJob>,
) {
    val candidates = db.read { it.getEnivelCandidates(clock.today()) }
    // eNivel rejects the whole known-students question if one identifier in it is invalid
    val (validCandidates, invalidCandidates) =
        candidates.partition { isAcceptedByEnivel(it.ssn.value) }
    if (invalidCandidates.isNotEmpty()) {
        val skippedChildIds = invalidCandidates.map { it.childId }
        logger.warn(
            mapOf(
                "eventCode" to "ENIVEL_CANDIDATES_SKIPPED",
                "count" to skippedChildIds.size,
                "childIds" to skippedChildIds,
            ),
        ) {
            "Skipped ${skippedChildIds.size} eNivel candidates with an invalid SSN: $skippedChildIds"
        }
    }

    var firstFailure: Exception? = null
    val knownChildIds =
        validCandidates.chunked(KNOWN_CHILDREN_BATCH_SIZE).flatMapIndexed { index, batch ->
            try {
                val known = client.getKnownChildren(batch.map { it.ssn })
                batch.filter { it.ssn in known }.map { it.childId }
            } catch (e: Exception) {
                logKnownChildrenFailure(index, batch.size, e)
                firstFailure = firstFailure ?: e
                emptyList()
            }
        }

    db.transaction { tx ->
        tx.removeUnclaimedJobs(setOf(AsyncJobType(AsyncJob.PushChildToEnivel::class)))
        asyncJobRunner.plan(
            tx,
            knownChildIds.map { AsyncJob.PushChildToEnivel(it) },
            retryCount = 1,
            runAt = clock.now(),
        )
    }

    logger.info(
        mapOf(
            "eventCode" to "ENIVEL_PUSH_PLANNED",
            "candidates" to candidates.size,
            "known" to knownChildIds.size,
        ),
    ) {
        "Planned ${knownChildIds.size} eNivel push jobs (candidates: ${candidates.size})"
    }

    // Thrown only now, so that the children of the batches that succeeded are still planned
    firstFailure?.let { throw it }
}

// eNivel accepts only the individual numbers that are given to people, 002 and up
private fun isAcceptedByEnivel(ssn: String): Boolean =
    isValidSSN(ssn) && ssn.substring(7, 10).toInt() >= 2

private fun logKnownChildrenFailure(batchIndex: Int, batchSize: Int, failure: Exception) {
    val description = FailureDescription(failure)
    logger.warn(
        mapOf(
            "eventCode" to "ENIVEL_KNOWN_CHILDREN_FAILED",
            "batchIndex" to batchIndex,
            "batchSize" to batchSize,
        ) + description.fields,
    ) {
        "eNivel known-students question $batchIndex ($batchSize candidates) failed: $description"
    }
}

/**
 * Sends the child's student record and each due document to eNivel, and records each stored
 * document. The record and the documents are sent independently of each other's failures; if any of
 * them failed, throws at the end with the child's and the failed documents' ids.
 */
fun pushChildToEnivel(
    db: Database.Connection,
    clock: EvakaClock,
    client: EnivelClient,
    documentClient: DocumentService,
    childId: ChildId,
) {
    val source = db.read { it.getEnivelStudentSource(childId) }
    if (source == null) {
        logger.info(mapOf("eventCode" to "ENIVEL_STUDENT_SOURCE_MISSING", "childId" to childId)) {
            "eNivel push skipped: child $childId is not one whose data is sent"
        }
        return
    }

    val student = pushStudentRecord(client, childId, source)
    if (student == StudentPush.Refused) return

    val documents = pushDueDocuments(db, client, documentClient, childId, source.ssn, clock.now())

    val studentStored = student == StudentPush.Stored
    logger.info(
        mapOf(
            "eventCode" to "ENIVEL_CHILD_PUSHED",
            "childId" to childId,
            "studentStored" to studentStored,
            "documentIds" to documents.pushedIds,
        ),
    ) {
        "eNivel push of child $childId: student record stored: $studentStored, documents pushed: ${documents.pushedIds}"
    }

    val studentFailure = (student as? StudentPush.Failed)?.failure
    val firstFailure = studentFailure ?: documents.firstFailure
    if (firstFailure != null) {
        throw EnivelPushFailedException(
            childId,
            studentFailed = studentFailure != null,
            documents.failedIds,
            firstFailure,
        )
    }
}

private sealed interface StudentPush {
    data object Stored : StudentPush

    /** The record cannot be built from the child's data. The documents are still sent. */
    data object Unsendable : StudentPush

    /** eNivel does not take this child's data, so the documents are not sent either. */
    data object Refused : StudentPush

    /** The documents are still sent. */
    data class Failed(val failure: Exception) : StudentPush
}

private fun pushStudentRecord(
    client: EnivelClient,
    childId: ChildId,
    source: EnivelStudentSource,
): StudentPush {
    val student =
        when (val result = buildEnivelStudent(source)) {
            is EnivelStudentResult.Unsendable -> {
                logStudentUnsendable(childId, result.reason)
                return StudentPush.Unsendable
            }
            is EnivelStudentResult.Ok -> result
        }
    if (student.truncated.isNotEmpty()) {
        logger.warn(
            mapOf(
                "eventCode" to "ENIVEL_STUDENT_TRUNCATED",
                "childId" to childId,
                "fields" to student.truncated,
            ),
        ) {
            "eNivel student record of child $childId was cut to fit: ${student.truncated}"
        }
    }
    return try {
        when (client.putStudent(childId, student.student)) {
            EnivelPutResult.STORED -> StudentPush.Stored
            EnivelPutResult.STUDENT_NOT_KNOWN -> {
                logStudentNotKnown(childId)
                StudentPush.Refused
            }
            // eNivel ties the henkilötunnus to another student record, and the documents carry
            // only the henkilötunnus, so they could be filed under that record
            EnivelPutResult.IDENTIFIER_IN_USE -> {
                logStudentUnsendable(childId, "identifier-in-use")
                StudentPush.Refused
            }
        }
    } catch (e: Exception) {
        logPushFailure("ENIVEL_STUDENT_PUSH_FAILED", childId, null, e)
        StudentPush.Failed(e)
    }
}

private class DocumentsPush(
    val pushedIds: List<ChildDocumentId>,
    val failedIds: List<ChildDocumentId>,
    val firstFailure: Exception?,
)

private fun pushDueDocuments(
    db: Database.Connection,
    client: EnivelClient,
    documentClient: DocumentService,
    childId: ChildId,
    ssn: Sensitive<String>,
    now: HelsinkiDateTime,
): DocumentsPush {
    val pushedIds = mutableListOf<ChildDocumentId>()
    val failedIds = mutableListOf<ChildDocumentId>()
    var firstFailure: Exception? = null
    for (document in db.read { it.getChildDocumentsDueForEnivel(childId) }) {
        try {
            val pdf =
                documentClient
                    .get(documentClient.locate(DocumentKey.ChildDocument(document.documentKey)))
                    .bytes
            if (pdf.size > MAX_PDF_BYTES) throw EnivelPdfTooLargeException(document.id, pdf.size)
            val metadata =
                EnivelDocumentMetadata(
                    socialSecurityNumber = ssn,
                    title = document.title.withoutControlCharacters().take(MAX_TITLE_LENGTH),
                    documentDate = document.documentDate,
                )
            when (client.putDocument(document.id, metadata, pdf)) {
                EnivelPutResult.STORED -> {
                    db.transaction {
                        it.markChildDocumentPushedToEnivel(document.id, document.documentKey, now)
                    }
                    pushedIds += document.id
                }
                EnivelPutResult.STUDENT_NOT_KNOWN -> {
                    logStudentNotKnown(childId)
                    break
                }
                EnivelPutResult.IDENTIFIER_IN_USE ->
                    throw EnivelDocumentIdentifierInUseException(document.id)
            }
        } catch (e: Exception) {
            logPushFailure("ENIVEL_DOCUMENT_PUSH_FAILED", childId, document.id, e)
            firstFailure = firstFailure ?: e
            failedIds += document.id
        }
    }
    return DocumentsPush(pushedIds, failedIds, firstFailure)
}

private fun logStudentUnsendable(childId: ChildId, reason: String) =
    logger.warn(
        mapOf(
            "eventCode" to "ENIVEL_STUDENT_UNSENDABLE",
            "childId" to childId,
            "reason" to reason,
        ),
    ) {
        "eNivel student record of child $childId cannot be sent: $reason"
    }

private fun logPushFailure(
    eventCode: String,
    childId: ChildId,
    documentId: ChildDocumentId?,
    failure: Exception,
) {
    val description = FailureDescription(failure)
    logger.warn(
        mapOf("eventCode" to eventCode, "childId" to childId, "documentId" to documentId) +
            description.fields,
    ) {
        "eNivel push of child $childId" +
            (documentId?.let { ", document $it," } ?: "") +
            " failed: $description"
    }
}

/**
 * What may reach the log of a failure: the exception's class and, from eNivel, the status and
 * problem type.
 */
private class FailureDescription(failure: Exception) {
    private val exception = failure.javaClass.simpleName
    private val clientFailure = failure as? EnivelClientException

    val fields: Map<String, Any?> =
        mapOf(
            "exception" to exception,
            "status" to clientFailure?.status,
            "problemType" to clientFailure?.problemType,
        )

    override fun toString(): String =
        exception + (clientFailure?.let { " status ${it.status}, type ${it.problemType}" } ?: "")
}

private fun logStudentNotKnown(childId: ChildId) =
    logger.info(mapOf("eventCode" to "ENIVEL_STUDENT_NOT_KNOWN", "childId" to childId)) {
        "eNivel no longer knows child $childId, nothing more is sent"
    }

private class EnivelDocumentIdentifierInUseException(documentId: ChildDocumentId) :
    RuntimeException("eNivel refused child document $documentId: its identifier is in use")

private class EnivelPdfTooLargeException(documentId: ChildDocumentId, size: Int) :
    RuntimeException(
        "The PDF of child document $documentId is $size bytes, over eNivel's limit of $MAX_PDF_BYTES",
    )

/**
 * The cause is not attached: only ids, class names, statuses and problem types may reach the log.
 */
class EnivelPushFailedException(
    childId: ChildId,
    studentFailed: Boolean,
    failedDocumentIds: List<ChildDocumentId>,
    firstFailure: Exception,
) :
    RuntimeException(
        "eNivel push of child $childId failed (student record failed: $studentFailed, " +
            "failed documents: $failedDocumentIds), first failure: " +
            FailureDescription(firstFailure),
    )
