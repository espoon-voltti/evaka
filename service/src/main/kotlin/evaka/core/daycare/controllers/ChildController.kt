// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.daycare.controllers

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.daycare.createChild
import evaka.core.daycare.getChild
import evaka.core.daycare.updateChild
import evaka.core.nekku.NekkuProductMealType
import evaka.core.nekku.NekkuSpecialDietChoices
import evaka.core.person.PersonBasicInfo
import evaka.core.person.getFosterParentsForChildren
import evaka.core.person.getGuardiansForChildren
import evaka.core.person.getPersonById
import evaka.core.person.updatePreferredName
import evaka.core.shared.ChildId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.BadRequest
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.NotFound
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import evaka.core.specialdiet.MealTexture
import evaka.core.specialdiet.SpecialDiet
import org.jdbi.v3.core.mapper.Nested
import org.jdbi.v3.json.Json
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class ChildController(
    private val accessControl: AccessControl,
    private val featureConfig: FeatureConfig,
) {
    @GetMapping("/employee/children/{childId}")
    fun getChild(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
    ): ChildResponse {
        val audit = AuditContext().add(childId)
        return db.connect { dbc ->
                dbc.read { tx ->
                    accessControl.requirePermissionFor(tx, user, clock, Action.Child.READ, childId)
                    val child =
                        tx.getPersonById(childId) ?: throw NotFound("Child $childId not found")

                    val childHasGuardian =
                        tx.getGuardiansForChildren(listOf(childId))
                            .map { it.key to it.value.isNotEmpty() }
                            .toMap()

                    val childHasFosterParent =
                        tx.getFosterParentsForChildren(listOf(childId))
                            .map { it.key to it.value.isNotEmpty() }
                            .toMap()

                    ChildResponse(
                        person = PersonBasicInfo.from(child),
                        permittedActions =
                            accessControl.getPermittedActions(tx, user, clock, childId),
                        permittedPersonActions =
                            accessControl.getPermittedActions(tx, user, clock, childId),
                        assistanceNeedVoucherCoefficientsEnabled =
                            !featureConfig.valueDecisionCapacityFactorEnabled,
                        hasGuardian =
                            childHasGuardian[childId] ?: false ||
                                childHasFosterParent[childId] ?: false,
                    )
                }
            }
            .also { audit.log(Audit.PersonRead, clock) }
    }

    @GetMapping("/employee/children/{childId}/additional-information")
    fun getAdditionalInfo(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
    ): AdditionalInformation {
        val audit = AuditContext().add(childId)
        return db.connect { dbc ->
                dbc.read {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Child.READ_ADDITIONAL_INFO,
                        childId,
                    )
                    it.getAdditionalInformation(childId)
                }
            }
            .also { audit.log(Audit.ChildAdditionalInformationRead, clock) }
    }

    @PutMapping("/employee/children/{childId}/additional-information")
    fun updateAdditionalInfo(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
        @RequestBody data: AdditionalInformation,
    ) {
        if (
            data.nekkuDiet == NekkuProductMealType.VEGAN &&
                data.nekkuSpecialDietChoices.isNotEmpty()
        ) {
            throw BadRequest(
                "Vegan Nekku diet and special diet choices cannot both be set",
                errorCode = "NEKKU_VEGAN_AND_SPECIAL_DIET_BOTH_SET",
            )
        }
        val audit = AuditContext().add(childId)
        db.connect { dbc ->
                dbc.transaction {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Child.UPDATE_ADDITIONAL_INFO,
                        childId,
                    )
                    it.upsertAdditionalInformation(childId, data, clock.now())
                }
            }
            .also { audit.log(Audit.ChildAdditionalInformationUpdate, clock) }
    }

    data class ChildResponse(
        val person: PersonBasicInfo,
        val permittedActions: Set<Action.Child>,
        val permittedPersonActions: Set<Action.Person>,
        val assistanceNeedVoucherCoefficientsEnabled: Boolean,
        val hasGuardian: Boolean,
    )
}

fun Database.Read.getAdditionalInformation(childId: ChildId): AdditionalInformation {
    val child = getChild(childId)
    return child?.additionalInformation ?: AdditionalInformation()
}

fun Database.Transaction.upsertAdditionalInformation(
    childId: ChildId,
    data: AdditionalInformation,
    now: HelsinkiDateTime,
) {
    updatePreferredName(childId, data.preferredName)
    val child = getChild(childId)
    if (child != null) {
        updateChild(child.copy(additionalInformation = data), now)
    } else {
        createChild(Child(id = childId, additionalInformation = data), now)
    }
}

data class Child(val id: ChildId, @Nested val additionalInformation: AdditionalInformation)

data class AdditionalInformation(
    val allergies: String = "",
    val diet: String = "",
    val additionalInfo: String = "",
    val preferredName: String = "",
    val medication: String = "",
    val languageAtHome: String = "",
    val languageAtHomeDetails: String = "",
    @Nested("special_diet") val specialDiet: SpecialDiet? = null,
    @Nested("meal_texture") val mealTexture: MealTexture? = null,
    val nekkuDiet: NekkuProductMealType? = null,
    val participatesInBreakfast: Boolean = true,
    @Json val nekkuSpecialDietChoices: List<NekkuSpecialDietChoices> = emptyList(),
)
