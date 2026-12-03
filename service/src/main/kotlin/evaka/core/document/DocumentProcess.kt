// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document

import evaka.core.placement.PlacementType
import evaka.core.shared.DocumentProcessId
import evaka.core.shared.DocumentProcessStepId
import evaka.core.shared.db.Database
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.UiLanguage
import org.jdbi.v3.json.Json

/**
 * An admin-defined case process. Its templates are ordered in steps: the first step's document
 * opens a case, and the documents of later steps join that case. The settings here are shared by
 * every document of the case. A case copies the process definition number and the archive period
 * when it opens, so later edits only affect new cases. The process has no validity of its own: it
 * accepts new cases while every step has a valid template.
 */
data class DocumentProcess(
    val id: DocumentProcessId,
    val name: String,
    val language: UiLanguage,
    val processDefinitionNumber: String,
    val archiveDurationMonths: Int,
    val placementTypes: Set<PlacementType>,
    val archiveExternally: Boolean,
    val published: Boolean,
    @Json val steps: List<DocumentProcessStep>,
)

/**
 * A step fixes the type of its templates. The short name is how staff see the step's document, for
 * example in the button that starts the step.
 */
data class DocumentProcessStep(
    val id: DocumentProcessStepId,
    val stepNumber: Int,
    val type: ChildDocumentType,
    val documentShortName: String,
)

data class DocumentProcessRequest(
    val name: String,
    val language: UiLanguage,
    val processDefinitionNumber: String,
    val archiveDurationMonths: Int,
    val placementTypes: Set<PlacementType>,
    val archiveExternally: Boolean,
) {
    init {
        if (name.isBlank()) throw BadRequest("Process name must not be blank")
        if (processDefinitionNumber.isBlank())
            throw BadRequest("Process definition number must not be blank")
        if (archiveDurationMonths < 1) throw BadRequest("Archive duration must be positive")
    }
}

data class DocumentProcessStepRequest(val type: ChildDocumentType, val documentShortName: String) {
    init {
        if (documentShortName.isBlank()) throw BadRequest("Document short name must not be blank")
    }
}

/** Later steps can only follow a step whose type allows it, so a decision always ends a process */
fun validateStepOrder(types: List<ChildDocumentType>) {
    types.dropLast(1).forEachIndexed { index, type ->
        if (!type.canPrecedeSteps) throw BadRequest("A step can't follow step ${index + 1} ($type)")
    }
}

fun Database.Read.validateProcessCanBePublished(process: DocumentProcess) {
    if (process.steps.isEmpty()) throw BadRequest("A process needs at least one step")
    process.steps.forEach { step ->
        if (!stepHasTemplates(step.id))
            throw BadRequest("Step ${step.stepNumber} has no document templates")
    }
    val lastType = process.steps.maxBy { it.stepNumber }.type
    if (!lastType.canBeLastStep) throw BadRequest("A process can't end with a step of $lastType")
}
