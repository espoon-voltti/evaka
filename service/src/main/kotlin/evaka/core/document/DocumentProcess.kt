// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.document

import evaka.core.placement.PlacementType
import evaka.core.shared.DocumentProcessId
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.UiLanguage

/**
 * An admin-defined case process. Any of its templates can open a case for a child, and the
 * documents of the process's other templates then join that case while it's open. The settings here
 * are shared by every document of the case. A case copies the process definition number and the
 * archive period when it opens, so later edits only affect new cases.
 */
data class DocumentProcess(
    val id: DocumentProcessId,
    val name: String,
    val language: UiLanguage,
    val processDefinitionNumber: String,
    val archiveDurationMonths: Int,
    val placementTypes: Set<PlacementType>,
    val archiveExternally: Boolean,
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
