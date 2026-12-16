// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.children

import evaka.core.placement.PlacementType
import evaka.core.shared.ChildId
import evaka.core.shared.ChildImageId
import evaka.core.shared.DaycareId
import evaka.core.shared.GroupId
import evaka.core.shared.PersonId
import evaka.core.shared.security.Action
import java.time.LocalDate
import org.jdbi.v3.core.mapper.Nested
import org.jdbi.v3.core.mapper.PropagateNull

data class Group(@PropagateNull val id: GroupId, val name: String)

data class Unit(@PropagateNull val id: DaycareId, val name: String)

data class Child(
    val id: ChildId,
    val firstName: String,
    val preferredName: String,
    val lastName: String,
    val duplicateOf: PersonId?,
    val imageId: ChildImageId?,
    @Nested("group") val group: Group?,
    @Nested("unit") val unit: Unit?,
    @Nested("current_or_next_placement") val currentOrNextPlacement: CurrentOrNextPlacement?,
)

data class CurrentOrNextPlacement(
    @PropagateNull val type: PlacementType,
    val startDate: LocalDate,
    val isCalendarOpen: Boolean,
    @Nested("unit") val unit: Unit,
)

data class ChildAndPermittedActions(
    val id: ChildId,
    val firstName: String,
    val preferredName: String,
    val lastName: String,
    val duplicateOf: PersonId?,
    val imageId: ChildImageId?,
    @Nested("group") val group: Group?,
    @Nested("unit") val unit: Unit?,
    val currentOrNextPlacement: CurrentOrNextPlacement?,
    val permittedActions: Set<Action.Citizen.Child>,
    val serviceApplicationCreationPossible: Boolean,
    val absenceApplicationCreationPossible: Boolean,
) {
    companion object {
        fun fromChild(
            child: Child,
            permittedActions: Set<Action.Citizen.Child>,
            serviceApplicationCreationPossible: Boolean,
            absenceApplicationCreationPossible: Boolean,
        ) =
            ChildAndPermittedActions(
                id = child.id,
                firstName = child.firstName,
                preferredName = child.preferredName,
                lastName = child.lastName,
                duplicateOf = child.duplicateOf,
                imageId = child.imageId,
                group = child.group,
                unit = child.unit,
                currentOrNextPlacement = child.currentOrNextPlacement,
                permittedActions = permittedActions,
                serviceApplicationCreationPossible = serviceApplicationCreationPossible,
                absenceApplicationCreationPossible = absenceApplicationCreationPossible,
            )
    }
}
