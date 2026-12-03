// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.shared.DocumentProcessId
import evaka.core.shared.DocumentProcessStepId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.NotFound
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/employee/document-processes")
class DocumentProcessController(private val accessControl: AccessControl) {
    @GetMapping
    fun getDocumentProcesses(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
    ): List<DocumentProcess> {
        val audit = AuditContext()
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Global.READ_DOCUMENT_PROCESSES,
                    )
                    tx.getDocumentProcesses().also { processes ->
                        audit.add(processes.map { it.id })
                    }
                }
            }
            .also { audit.log(Audit.DocumentProcessRead, clock) }
    }

    @GetMapping("/{processId}")
    fun getDocumentProcess(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable processId: DocumentProcessId,
    ): DocumentProcess {
        val audit = AuditContext().add(processId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.DocumentProcess.READ,
                        processId,
                    )
                    tx.getDocumentProcess(processId) ?: throw NotFound()
                }
            }
            .also { audit.log(Audit.DocumentProcessRead, clock) }
    }

    @PostMapping
    fun createDocumentProcess(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody body: DocumentProcessRequest,
    ): DocumentProcess {
        val audit = AuditContext()
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Global.CREATE_DOCUMENT_PROCESS,
                    )
                    tx.insertDocumentProcess(body, published = false).let { id ->
                        audit.add(id)
                        tx.getDocumentProcess(id)!!
                    }
                }
            }
            .also { audit.log(Audit.DocumentProcessCreate, clock) }
    }

    @PutMapping("/{processId}")
    fun updateDocumentProcess(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable processId: DocumentProcessId,
        @RequestBody body: DocumentProcessRequest,
    ) {
        val audit = AuditContext().add(processId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.DocumentProcess.UPDATE,
                        processId,
                    )
                    val process = tx.getDocumentProcess(processId) ?: throw NotFound()
                    if (
                        process.language != body.language &&
                            (process.published ||
                                tx.documentProcessHasPublishedTemplates(processId))
                    ) {
                        throw BadRequest(
                            "The language of a process can't be changed once it's in use",
                        )
                    }
                    tx.updateDocumentProcess(processId, body)
                }
            }
            .also { audit.log(Audit.DocumentProcessUpdate, clock) }
    }

    @PutMapping("/{processId}/publish")
    fun publishDocumentProcess(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable processId: DocumentProcessId,
    ) {
        val audit = AuditContext().add(processId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.DocumentProcess.PUBLISH,
                        processId,
                    )
                    val process = tx.getDocumentProcess(processId) ?: throw NotFound()
                    if (process.published) throw BadRequest("The process is already published")
                    tx.validateProcessCanBePublished(process)
                    tx.publishDocumentProcess(processId)
                }
            }
            .also { audit.log(Audit.DocumentProcessPublish, clock) }
    }

    @DeleteMapping("/{processId}")
    fun deleteDocumentProcess(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable processId: DocumentProcessId,
    ) {
        val audit = AuditContext().add(processId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.DocumentProcess.DELETE,
                        processId,
                    )
                    if (tx.documentProcessHasTemplates(processId))
                        throw BadRequest("A process with templates can't be deleted")
                    tx.deleteDocumentProcess(processId)
                }
            }
            .also { audit.log(Audit.DocumentProcessDelete, clock) }
    }

    @PostMapping("/{processId}/steps")
    fun createDocumentProcessStep(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable processId: DocumentProcessId,
        @RequestBody body: DocumentProcessStepRequest,
    ): DocumentProcessStepId {
        val audit = AuditContext().add(processId)
        return db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.DocumentProcess.UPDATE,
                        processId,
                    )
                    val process = tx.getDocumentProcess(processId) ?: throw NotFound()
                    if (process.published)
                        throw BadRequest("The steps of a published process can't be changed")
                    validateStepOrder(process.steps.map { it.type } + body.type)
                    tx.insertDocumentProcessStep(processId, body).also { audit.add(it) }
                }
            }
            .also { audit.log(Audit.DocumentProcessUpdate, clock) }
    }

    /**
     * The short name can always be corrected. The type can change only in a draft process, and only
     * while the step has no templates, because the templates share the step's type.
     */
    @PutMapping("/{processId}/steps/{stepId}")
    fun updateDocumentProcessStep(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable processId: DocumentProcessId,
        @PathVariable stepId: DocumentProcessStepId,
        @RequestBody body: DocumentProcessStepRequest,
    ) {
        val audit = AuditContext().add(processId).add(stepId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.DocumentProcess.UPDATE,
                        processId,
                    )
                    val process = tx.getDocumentProcess(processId) ?: throw NotFound()
                    val step = process.steps.find { it.id == stepId } ?: throw NotFound()
                    if (step.type != body.type) {
                        if (process.published)
                            throw BadRequest("The steps of a published process can't be changed")
                        if (tx.stepHasTemplates(stepId))
                            throw BadRequest("The type of a step with templates can't be changed")
                        validateStepOrder(
                            process.steps.map { if (it.id == stepId) body.type else it.type },
                        )
                    }
                    tx.updateDocumentProcessStep(stepId, body)
                }
            }
            .also { audit.log(Audit.DocumentProcessUpdate, clock) }
    }

    /** Only the last, empty step of a draft process can be removed, so no gaps are left */
    @DeleteMapping("/{processId}/steps/{stepId}")
    fun deleteDocumentProcessStep(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable processId: DocumentProcessId,
        @PathVariable stepId: DocumentProcessStepId,
    ) {
        val audit = AuditContext().add(processId).add(stepId)
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.DocumentProcess.UPDATE,
                        processId,
                    )
                    val process = tx.getDocumentProcess(processId) ?: throw NotFound()
                    val step = process.steps.find { it.id == stepId } ?: throw NotFound()
                    if (process.published)
                        throw BadRequest("The steps of a published process can't be changed")
                    if (step.stepNumber != process.steps.maxOf { it.stepNumber })
                        throw BadRequest("Only the last step can be removed")
                    if (tx.stepHasTemplates(stepId))
                        throw BadRequest("A step with templates can't be removed")
                    tx.deleteDocumentProcessStep(stepId)
                }
            }
            .also { audit.log(Audit.DocumentProcessUpdate, clock) }
    }
}
