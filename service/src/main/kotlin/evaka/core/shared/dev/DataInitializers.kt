// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.shared.dev

import evaka.core.absence.application.AbsenceApplication
import evaka.core.application.ApplicationStatus
import evaka.core.application.ApplicationType
import evaka.core.application.persistence.DatabaseForm
import evaka.core.application.persistence.club.ClubFormV0
import evaka.core.application.persistence.daycare.DaycareFormV0
import evaka.core.assistanceaction.insertAssistanceActionOptionRefs
import evaka.core.attendance.StaffAttendanceType
import evaka.core.daycare.ClubTerm
import evaka.core.decision.DecisionStatus
import evaka.core.decision.DecisionType
import evaka.core.decision.reasoning.DecisionReasoningCollectionType
import evaka.core.document.ChildDocumentType
import evaka.core.identity.ExternalId
import evaka.core.incomestatement.IncomeStatementBody
import evaka.core.incomestatement.IncomeStatementStatus
import evaka.core.incomestatement.insertIncomeStatement
import evaka.core.invoicing.domain.FeeAlterationType
import evaka.core.invoicing.domain.FeeThresholds
import evaka.core.invoicing.domain.IncomeEffect
import evaka.core.invoicing.domain.IncomeValue
import evaka.core.invoicing.domain.InvoiceStatus
import evaka.core.invoicing.service.ProductKey
import evaka.core.messaging.createPersonMessageAccount
import evaka.core.placement.PlacementType
import evaka.core.reports.KoskiStudyRightType
import evaka.core.serviceneed.ServiceNeedOption
import evaka.core.serviceneed.ServiceNeedOptionFee
import evaka.core.shared.AbsenceApplicationId
import evaka.core.shared.AbsenceId
import evaka.core.shared.ApplicationId
import evaka.core.shared.AreaId
import evaka.core.shared.AssistanceActionId
import evaka.core.shared.AssistanceActionOptionId
import evaka.core.shared.AssistanceFactorId
import evaka.core.shared.AssistanceNeedVoucherCoefficientId
import evaka.core.shared.AttendanceReservationId
import evaka.core.shared.BackupCareId
import evaka.core.shared.BackupPickupId
import evaka.core.shared.CalendarEventAttendeeId
import evaka.core.shared.CalendarEventId
import evaka.core.shared.CalendarEventTimeId
import evaka.core.shared.CaseProcessId
import evaka.core.shared.ChildAttendanceId
import evaka.core.shared.ChildDocumentDecisionId
import evaka.core.shared.ChildDocumentId
import evaka.core.shared.ChildId
import evaka.core.shared.ClubTermId
import evaka.core.shared.DailyServiceTimeNotificationId
import evaka.core.shared.DailyServiceTimesId
import evaka.core.shared.DaycareAssistanceId
import evaka.core.shared.DaycareCaretakerId
import evaka.core.shared.DaycareId
import evaka.core.shared.DecisionGenericReasoningId
import evaka.core.shared.DecisionId
import evaka.core.shared.DecisionIndividualReasoningId
import evaka.core.shared.DocumentProcessId
import evaka.core.shared.DocumentProcessStepId
import evaka.core.shared.DocumentTemplateId
import evaka.core.shared.EmployeeId
import evaka.core.shared.EmployeePinId
import evaka.core.shared.EvakaUserId
import evaka.core.shared.FamilyContactId
import evaka.core.shared.FeeAlterationId
import evaka.core.shared.FeeDecisionId
import evaka.core.shared.FeeThresholdsId
import evaka.core.shared.FosterParentId
import evaka.core.shared.GroupId
import evaka.core.shared.GroupPlacementId
import evaka.core.shared.IncomeId
import evaka.core.shared.IncomeStatementId
import evaka.core.shared.InvoiceCorrectionId
import evaka.core.shared.InvoiceId
import evaka.core.shared.InvoiceRowId
import evaka.core.shared.MessageThreadFolderId
import evaka.core.shared.MobileDeviceId
import evaka.core.shared.OtherAssistanceMeasureId
import evaka.core.shared.ParentshipId
import evaka.core.shared.PartnershipId
import evaka.core.shared.PaymentId
import evaka.core.shared.PedagogicalDocumentId
import evaka.core.shared.PersonId
import evaka.core.shared.PlacementId
import evaka.core.shared.PlacementPlanId
import evaka.core.shared.PreschoolAssistanceId
import evaka.core.shared.PreschoolTermId
import evaka.core.shared.ServiceApplicationId
import evaka.core.shared.ServiceNeedId
import evaka.core.shared.StaffAttendanceId
import evaka.core.shared.StaffAttendancePlanId
import evaka.core.shared.StaffAttendanceRealtimeId
import evaka.core.shared.VoucherValueDecisionId
import evaka.core.shared.auth.*
import evaka.core.shared.db.Database
import evaka.core.shared.domain.DateRange
import evaka.core.shared.domain.FiniteDateRange
import evaka.core.shared.domain.HelsinkiDateTime
import evaka.core.shared.domain.TimeRange
import evaka.core.shared.domain.europeHelsinki
import evaka.core.shared.security.upsertCitizenUser
import evaka.core.shared.security.upsertEmployeeUser
import evaka.core.shared.security.upsertMobileDeviceUser
import io.github.oshai.kotlinlogging.KotlinLogging
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.util.UUID
import org.jdbi.v3.json.Json
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.support.PathMatchingResourcePatternResolver

private val logger = KotlinLogging.logger {}

fun Database.Transaction.runSqlScript(path: String) {
    logger.info { "Running SQL script: $path" }
    ClassPathResource(path).inputStream.use {
        it.bufferedReader().readText().let { content -> execute { sql(content) } }
    }
}

/**
 * Run all SQL scripts from the given directory in lexicographical order.
 *
 * Merges files from all classpath roots that contain the directory (emulating Flyway's behavior).
 */
fun Database.Transaction.runSqlScripts(dir: String) {
    PathMatchingResourcePatternResolver()
        .getResources("classpath*:$dir/*.sql")
        .sortedBy { it.filename }
        .forEach { resource ->
            resource.inputStream.use {
                it.bufferedReader().readText().let { content -> execute { sql(content) } }
            }
        }
}

fun Database.Transaction.resetDatabase() {
    execute { sql("SELECT reset_database()") }
    execute {
        sql(
            "INSERT INTO evaka_user (id, type, name) VALUES ('00000000-0000-0000-0000-000000000000', 'SYSTEM', 'eVaka')",
        )
    }
}

const val INSERT_APPLICATION_PLACEMENT_TEST_DATA = false

fun Database.Transaction.ensureDevData() {
    if (createQuery { sql("SELECT count(*) FROM daycare") }.exactlyOne<Int>() == 0) {
        listOf(
                "dev-data/dev-data.sql",
                "dev-data/employees.sql",
                "dev-data/preschool-terms.sql",
                "dev-data/club-terms.sql",
            )
            .forEach { runSqlScript(it) }

        if (INSERT_APPLICATION_PLACEMENT_TEST_DATA) {
            insertApplicationPlacementTestData(tx = this)
        }
    }
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: AbsenceApplication): AbsenceApplicationId = createUpdate {
    sql(
        """
INSERT INTO absence_application (
    id,
    created_at,
    created_by,
    modified_at,
    modified_by,
    child_id,
    start_date,
    end_date,
    description,
    status,
    decided_at,
    decided_by,
    rejected_reason
) VALUES (
    ${bind(row.id)},
    ${bind(row.createdAt)},
    ${bind(row.createdBy)},
    ${bind(row.modifiedAt)},
    ${bind(row.modifiedBy)},
    ${bind(row.childId)},
    ${bind(row.startDate)},
    ${bind(row.endDate)},
    ${bind(row.description)},
    ${bind(row.status)},
    ${bind(row.decidedAt)},
    ${bind(row.decidedBy)},
    ${bind(row.rejectedReason)}
)
        """,
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevCareArea): AreaId = createUpdate {
    sql(
        """
INSERT INTO care_area (id, name, short_name, area_code, sub_cost_center)
VALUES (${bind(row.id)}, ${bind(row.name)}, ${bind(row.shortName)}, ${bind(row.areaCode)}, ${bind(row.subCostCenter)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(
    row: DevDailyServiceTimeNotification,
): DailyServiceTimeNotificationId = createUpdate {
    sql(
        """
INSERT INTO daily_service_time_notification (id, guardian_id, created_at)
VALUES (${bind(row.id)}, ${bind(row.guardianId)}, ${bind(row.createdAt)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

fun Database.Transaction.insert(holidayPeriod: DevHolidayPeriod) {
    createUpdate {
        sql(
            """
INSERT INTO holiday_period (id, period, reservations_open_on, reservation_deadline)
VALUES (
    ${bind(holidayPeriod.id)},
    ${bind(holidayPeriod.period)},
    ${bind(holidayPeriod.reservationsOpenOn)},
    ${bind(holidayPeriod.reservationDeadline)}
)
""",
        )
    }
        .execute()
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevDaycare): DaycareId = createUpdate {
    sql(
        """
INSERT INTO daycare (
    id, name, opening_date, closing_date, care_area_id, type, daily_preschool_time, daily_preparatory_time, daycare_apply_period, preschool_apply_period, club_apply_period, provider_type,
    capacity, language, ghost_unit, upload_to_varda, upload_children_to_varda, upload_to_koski, invoiced_by_municipality, cost_center, dw_cost_center,
    additional_info, phone, email, url,
    street_address, postal_code, post_office,
    location, mailing_street_address, mailing_po_box, mailing_postal_code, mailing_post_office,
    unit_manager_name, unit_manager_phone, unit_manager_email, preschool_manager_name,
    decision_daycare_name, decision_preschool_name, decision_handler, decision_handler_address,
    oph_unit_oid, oph_organizer_oid, operation_times, shift_care_operation_times, shift_care_open_on_holidays, enabled_pilot_features,
    finance_decision_handler, business_id, iban, provider_id, partner_code, mealtime_breakfast, mealtime_lunch, mealtime_snack,
    mealtime_supper, mealtime_evening_snack, with_school, nekku_order_reduction_percentage, nekku_no_weekend_meal_orders,
    service_worker_note
) VALUES (
    ${bind(row.id)}, ${bind(row.name)}, ${bind(row.openingDate)}, ${bind(row.closingDate)}, ${bind(row.areaId)},
    ${bind(row.type)}::care_types[], ${bind(row.dailyPreschoolTime)}, ${bind(row.dailyPreparatoryTime)}, ${bind(row.daycareApplyPeriod)},
    ${bind(row.preschoolApplyPeriod)}, ${bind(row.clubApplyPeriod)}, ${bind(row.providerType)}, ${bind(row.capacity)},
    ${bind(row.language)}, ${bind(row.ghostUnit)}, ${bind(row.uploadToVarda)}, ${bind(row.uploadChildrenToVarda)},
    ${bind(row.uploadToKoski)}, ${bind(row.invoicedByMunicipality)}, ${bind(row.costCenter)}, ${bind(row.dwCostCenter)},
    ${bind(row.additionalInfo)}, ${bind(row.phone)}, ${bind(row.email)}, ${bind(row.url)}, ${bind(row.visitingAddress.streetAddress)},
    ${bind(row.visitingAddress.postalCode)}, ${bind(row.visitingAddress.postOffice)}, ${bind(row.location)},
    ${bind(row.mailingAddress.streetAddress)}, ${bind(row.mailingAddress.poBox)}, ${bind(row.mailingAddress.postalCode)},
    ${bind(row.mailingAddress.postOffice)}, ${bind(row.unitManager.name)}, ${bind(row.unitManager.phone)}, ${bind(row.unitManager.email)}, ${bind(row.preschoolManagerName)},
    ${bind(row.decisionCustomization.daycareName)}, ${bind(row.decisionCustomization.preschoolName)}, ${bind(row.decisionCustomization.handler)},
    ${bind(row.decisionCustomization.handlerAddress)}, ${bind(row.ophUnitOid)}, ${bind(row.ophOrganizerOid)},
    ${bind(row.operationTimes)}, ${bind(row.shiftCareOperationTimes)}, ${bind(row.shiftCareOpenOnHolidays)}, ${bind(row.enabledPilotFeatures)}::pilot_feature[], ${bind(row.financeDecisionHandler)}, ${bind(row.businessId)},
    ${bind(row.iban)}, ${bind(row.providerId)}, ${bind(row.partnerCode)}, ${bind(row.mealtimeBreakfast)}, ${bind(row.mealtimeLunch)}, ${bind(row.mealtimeSnack)},
    ${bind(row.mealtimeSupper)}, ${bind(row.mealtimeEveningSnack)}, ${bind(row.withSchool)}, ${bind(row.nekkuOrderReductionPercentage)}, ${bind(row.nekkuNoWeekendMealOrders)},
    ${bind(row.serviceWorkerNote)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

fun Database.Transaction.updateDaycareAcl(
    daycareId: DaycareId,
    externalId: ExternalId,
    role: UserRole,
) {
    createUpdate {
        sql(
            "INSERT INTO daycare_acl (employee_id, daycare_id, role) VALUES ((SELECT id from employee where external_id = ${bind(externalId)}), ${bind(daycareId)}, ${bind(role)})",
        )
    }
        .execute()
}

fun Database.Transaction.updateDaycareAclWithEmployee(
    daycareId: DaycareId,
    employeeId: EmployeeId,
    role: UserRole,
) {
    createUpdate {
        sql(
            "INSERT INTO daycare_acl (employee_id, daycare_id, role) VALUES (${bind(employeeId)}, ${bind(daycareId)}, ${bind(role)})",
        )
    }
        .execute()
}

fun Database.Transaction.insertEmployeeToDaycareGroupAcl(groupId: GroupId, employeeId: EmployeeId) {
    createUpdate {
        sql(
            "INSERT INTO daycare_group_acl (employee_id, daycare_group_id) VALUES (${bind(employeeId)}, ${bind(groupId)})",
        )
    }
        .execute()
}

fun Database.Transaction.createMobileDeviceToUnit(
    id: MobileDeviceId,
    unitId: DaycareId,
    name: String = "Nimeämätön laite",
) {
    createUpdate {
        sql(
            """
INSERT INTO mobile_device (id, unit_id, name) VALUES (${bind(id)}, ${bind(unitId)}, ${bind(name)});
INSERT INTO evaka_user (id, type, mobile_device_id, name) VALUES (${bind(id)}, 'MOBILE_DEVICE', ${bind(id)}, ${bind(name)});
""",
        )
    }
        .execute()
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevEmployee) = createUpdate {
    sql(
        """
INSERT INTO employee (id, created, preferred_first_name, first_name, last_name, email, external_id, employee_number, roles, last_login, active, social_security_number)
VALUES (${bind(row.id)}, ${bind(row.created)}, ${bind(row.preferredFirstName)}, ${bind(row.firstName)}, ${bind(row.lastName)}, ${bind(row.email)}, ${bind(row.externalId)}, ${bind(row.employeeNumber)}, ${bind(row.roles)}::user_role[], ${bind(row.lastLogin)}, ${bind(row.active)}, ${bind(row.ssn)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne<EmployeeId>()
    .also { upsertEmployeeUser(it) }

@IgnorableReturnValue
fun Database.Transaction.insert(
    row: DevEmployee,
    unitRoles: Map<DaycareId, UserRole> = mapOf(),
    groupAcl: Map<DaycareId, Collection<GroupId>> = mapOf(),
    endDate: LocalDate? = null,
    now: HelsinkiDateTime = HelsinkiDateTime.now(),
) = createUpdate {
    sql(
        """
INSERT INTO employee (id, preferred_first_name, first_name, last_name, email, external_id, employee_number, roles, last_login, active)
VALUES (${bind(row.id)}, ${bind(row.preferredFirstName)}, ${bind(row.firstName)}, ${bind(row.lastName)}, ${bind(row.email)}, ${bind(row.externalId)}, ${bind(row.employeeNumber)}, ${bind(row.roles)}::user_role[], ${bind(row.lastLogin)}, ${bind(row.active)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne<EmployeeId>()
    .also { employeeId ->
        upsertEmployeeUser(employeeId)
        unitRoles.forEach { (daycareId, role) ->
            insertDaycareAclRow(daycareId, employeeId, role, endDate)
        }
        groupAcl.forEach { (daycareId, groups) ->
            syncDaycareGroupAcl(daycareId, employeeId, groups, now)
        }
    }

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevMobileDevice) = createUpdate {
    sql(
        """
INSERT INTO mobile_device (id, unit_id, name, long_term_token, push_notification_categories)
VALUES (${bind(row.id)}, ${bind(row.unitId)}, ${bind(row.name)}, ${bind(row.longTermToken)}, ${bind(row.pushNotificationCategories)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne<MobileDeviceId>()
    .also { upsertMobileDeviceUser(it) }

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevPersonalMobileDevice) = createUpdate {
    sql(
        """
INSERT INTO mobile_device (id, employee_id, name, long_term_token)
VALUES (${bind(row.id)}, ${bind(row.employeeId)}, ${bind(row.name)}, ${bind(row.longTermToken)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne<MobileDeviceId>()

enum class DevPersonType {
    CHILD,
    ADULT,
    RAW_ROW,
}

@IgnorableReturnValue
fun Database.Transaction.insert(person: DevPerson, type: DevPersonType): PersonId {
    val p = person.copy(updatedFromVtj = if (person.ssn != null) HelsinkiDateTime.now() else null)
    return createUpdate {
        sql(
            """
INSERT INTO person (
    id, date_of_birth, date_of_death, first_name, last_name, preferred_name,
    social_security_number, email, verified_email, phone, language, street_address,
    postal_code, post_office, mailing_street_address, mailing_postal_code, mailing_post_office,
    residence_code, restricted_details_enabled,
    restricted_details_end_date, invoicing_street_address, invoicing_postal_code, invoicing_post_office,
    updated_from_vtj, vtj_guardians_queried, vtj_dependants_queried, oph_person_oid, duplicate_of,
    disabled_email_types, municipality_of_residence, municipality_of_residence_code
) VALUES (
    ${bind(p.id)}, ${bind(p.dateOfBirth)}, ${bind(p.dateOfDeath)}, ${bind(p.firstName)}, ${bind(p.lastName)}, ${bind(p.preferredName)},
    ${bind(p.ssn)}, ${bind(p.email)}, ${bind(p.verifiedEmail)}, ${bind(p.phone)}, ${bind(p.language)}, ${bind(p.streetAddress)},
    ${bind(p.postalCode)}, ${bind(p.postOffice)}, ${bind(p.mailingStreetAddress)}, ${bind(p.mailingPostalCode)}, ${bind(p.mailingPostOffice)},
    ${bind(p.residenceCode)}, ${bind(p.restrictedDetailsEnabled)},
    ${bind(p.restrictedDetailsEndDate)}, ${bind(p.invoicingStreetAddress)}, ${bind(p.invoicingPostalCode)}, ${bind(p.invoicingPostOffice)},
    ${bind(p.updatedFromVtj)}, ${bind(p.vtjGuardiansQueried)}, ${bind(p.vtjDependantsQueried)}, ${bind(p.ophPersonOid)}, ${bind(p.duplicateOf)},
    ${bind(p.disabledEmailTypes)}, ${bind(p.municipalityOfResidence)}, ${bind(p.municipalityOfResidenceCode)}
)
RETURNING id
""",
        )
    }
        .executeAndReturnGeneratedKeys()
        .exactlyOne<PersonId>()
        .also { id ->
            when (type) {
                DevPersonType.CHILD -> {
                    insert(DevChild(id))
                }

                DevPersonType.ADULT -> {
                    upsertCitizenUser(id)
                    createPersonMessageAccount(id)
                }

                DevPersonType.RAW_ROW -> {}
            }
        }
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevParentship): ParentshipId = createUpdate {
    sql(
        """
INSERT INTO fridge_child (id, head_of_child, child_id, start_date, end_date, created_at, create_source, created_by_user, created_by_application, modify_source, modified_by_user, modified_at)
VALUES (${bind(row.id)}, ${bind(row.headOfChildId)}, ${bind(row.childId)}, ${bind(row.startDate)}, ${bind(row.endDate)}, ${bind(row.createdAt)}, NULL, NULL, NULL, NULL, NULL, NULL)
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insertTestPartnership(
    adult1: PersonId,
    adult2: PersonId,
    id: PartnershipId = PartnershipId(UUID.randomUUID()),
    startDate: LocalDate = LocalDate.of(2019, 1, 1),
    endDate: LocalDate? = null,
    createdAt: HelsinkiDateTime =
        HelsinkiDateTime.of(LocalDate.of(2019, 1, 1), LocalTime.of(12, 0, 0)),
): PartnershipId {
    insert(
        DevFridgePartner(
            partnershipId = id,
            indx = 1,
            otherIndx = 2,
            personId = adult1,
            startDate = startDate,
            endDate = endDate,
            createdAt = createdAt,
        ),
    )
    insert(
        DevFridgePartner(
            partnershipId = id,
            indx = 2,
            otherIndx = 1,
            personId = adult2,
            startDate = startDate,
            endDate = endDate,
            createdAt = createdAt,
        ),
    )
    return id
}

@IgnorableReturnValue
fun Database.Transaction.insertTestApplication(
    id: ApplicationId = ApplicationId(UUID.randomUUID()),
    type: ApplicationType,
    sentDate: LocalDate? = LocalDate.of(2019, 1, 1),
    dueDate: LocalDate? = LocalDate.of(2019, 5, 1),
    status: ApplicationStatus = ApplicationStatus.SENT,
    guardianId: PersonId,
    childId: ChildId,
    otherGuardians: Set<PersonId> = emptySet(),
    hideFromGuardian: Boolean = false,
    additionalDaycareApplication: Boolean = false,
    transferApplication: Boolean = false,
    allowOtherGuardianAccess: Boolean = true,
    document: DatabaseForm,
    confidential: Boolean? = null,
    modifiedAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    modifiedBy: EvakaUserId = AuthenticatedUser.SystemInternalUser.evakaUserId,
    processId: CaseProcessId? = null,
): ApplicationId {
    createUpdate {
        sql(
            """
INSERT INTO application (type, id, sentdate, duedate, status, guardian_id, child_id, origin, hidefromguardian, additionalDaycareApplication, transferApplication, allow_other_guardian_access, document, modified_at, modified_by, created_at, created_by, confidential, process_id)
VALUES (${bind(type)}, ${bind(id)}, ${bind(sentDate)}, ${bind(dueDate)}, ${bind(status)}::application_status_type, ${bind(guardianId)}, ${bind(childId)}, 'ELECTRONIC'::application_origin_type, ${bind(hideFromGuardian)}, ${bind(additionalDaycareApplication)}, ${bind(transferApplication)}, ${bind(allowOtherGuardianAccess)}, ${bindJson(document)}, ${bind(modifiedAt)}, ${bind(modifiedBy)}, ${bind(modifiedAt)}, ${bind(modifiedBy)}, ${bind(confidential)}, ${bind(processId)})
""",
        )
    }
        .execute()

    otherGuardians.forEach { otherGuardianId ->
        createUpdate {
            sql(
                """
INSERT INTO application_other_guardian (application_id, guardian_id) 
VALUES (${bind(id)}, ${bind(otherGuardianId)})
""",
            )
        }
            .execute()
    }

    return id
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevChild): ChildId = createUpdate {
    sql(
        """
INSERT INTO child (id, allergies, diet, medication, additionalinfo, language_at_home, language_at_home_details, diet_id, meal_texture_id, nekku_diet, participates_in_breakfast)
VALUES (${bind(row.id)}, ${bind(row.allergies)}, ${bind(row.diet)}, ${bind(row.medication)}, ${bind(row.additionalInfo)}, ${bind(row.languageAtHome)}, ${bind(row.languageAtHomeDetails)}, ${bind(row.dietId)}, ${bind(row.mealTextureId)}, ${bind(row.nekkuDiet)}, ${bind(row.participatesInBreakfast)})
ON CONFLICT(id) DO UPDATE
SET id = ${bind(row.id)}, allergies = ${bind(row.allergies)}, diet = ${bind(row.diet)}, medication = ${bind(row.medication)}, additionalInfo = ${bind(row.additionalInfo)}, language_at_home = ${bind(row.languageAtHome)}, language_at_home_details = ${bind(row.languageAtHomeDetails)}, diet_id = ${bind(row.dietId)}, meal_texture_id = ${bind(row.mealTextureId)}, nekku_diet= ${bind(row.nekkuDiet)}, participates_in_breakfast= ${bind(row.participatesInBreakfast)}
RETURNING id
    """,
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevPlacement): PlacementId = createUpdate {
    sql(
        """
INSERT INTO placement (id, type, child_id, unit_id, start_date, end_date, termination_requested_date, terminated_by, place_guarantee, created_at, created_by, source, source_application_id, source_service_application_id, modified_at, modified_by)
VALUES (${bind(row.id)}, ${bind(row.type)}, ${bind(row.childId)}, ${bind(row.unitId)}, ${bind(row.startDate)}, ${bind(row.endDate)}, ${bind(row.terminationRequestedDate)}, ${bind(row.terminatedBy)}, ${bind(row.placeGuarantee)}, ${bind(row.createdAt)}, ${bind(row.createdBy)}, ${bind(row.source)}, ${bind(row.sourceApplicationId)}, ${bind(row.sourceServiceApplicationId)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

fun Database.Transaction.insertServiceNeedOption(option: ServiceNeedOption) {
    createUpdate {
        sql(
            """
INSERT INTO service_need_option (id, name_fi, name_sv, name_en, valid_placement_type, default_option, fee_coefficient, occupancy_coefficient, occupancy_coefficient_under_3y, realized_occupancy_coefficient, realized_occupancy_coefficient_under_3y, daycare_hours_per_week, contract_days_per_month, daycare_hours_per_month, part_day, part_week, fee_description_fi, fee_description_sv, voucher_value_description_fi, voucher_value_description_sv, valid_from, valid_to, updated)
VALUES (${bind(option.id)}, ${bind(option.nameFi)}, ${bind(option.nameSv)}, ${bind(option.nameEn)}, ${bind(option.validPlacementType)}, ${bind(option.defaultOption)}, ${bind(option.feeCoefficient)}, ${bind(option.occupancyCoefficient)}, ${bind(option.occupancyCoefficientUnder3y)}, ${bind(option.realizedOccupancyCoefficient)}, ${bind(option.realizedOccupancyCoefficientUnder3y)}, ${bind(option.daycareHoursPerWeek)}, ${bind(option.contractDaysPerMonth)}, ${bind(option.daycareHoursPerMonth)}, ${bind(option.partDay)}, ${bind(option.partWeek)}, ${bind(option.feeDescriptionFi)}, ${bind(option.feeDescriptionSv)}, ${bind(option.voucherValueDescriptionFi)}, ${bind(option.voucherValueDescriptionSv)}, ${bind(option.validFrom)}, ${bind(option.validTo)}, ${bind(option.updated)})
""",
        )
    }
        .execute()
}

fun Database.Transaction.upsertServiceNeedOption(option: ServiceNeedOption) {
    createUpdate {
        sql(
            """
ALTER TABLE service_need_option DISABLE TRIGGER set_timestamp;
INSERT INTO service_need_option (id, name_fi, name_sv, name_en, valid_placement_type, default_option, fee_coefficient, occupancy_coefficient, occupancy_coefficient_under_3y, realized_occupancy_coefficient, realized_occupancy_coefficient_under_3y, daycare_hours_per_week, contract_days_per_month, daycare_hours_per_month, part_day, part_week, fee_description_fi, fee_description_sv, voucher_value_description_fi, voucher_value_description_sv, valid_from, valid_to, updated)
VALUES (${bind(option.id)}, ${bind(option.nameFi)}, ${bind(option.nameSv)}, ${bind(option.nameEn)}, ${bind(option.validPlacementType)}, ${bind(option.defaultOption)}, ${bind(option.feeCoefficient)}, ${bind(option.occupancyCoefficient)}, ${bind(option.occupancyCoefficientUnder3y)}, ${bind(option.realizedOccupancyCoefficient)}, ${bind(option.realizedOccupancyCoefficientUnder3y)}, ${bind(option.daycareHoursPerWeek)}, ${bind(option.contractDaysPerMonth)}, ${bind(option.daycareHoursPerMonth)}, ${bind(option.partDay)}, ${bind(option.partWeek)}, ${bind(option.feeDescriptionFi)}, ${bind(option.feeDescriptionSv)}, ${bind(option.voucherValueDescriptionFi)}, ${bind(option.voucherValueDescriptionSv)}, ${bind(option.validFrom)}, ${bind(option.validTo)}, ${bind(option.updated)})
ON CONFLICT (id) DO UPDATE SET updated = ${bind(option.updated)}, daycare_hours_per_week = ${bind(option.daycareHoursPerWeek)};
ALTER TABLE service_need_option ENABLE TRIGGER set_timestamp;
""",
        )
    }
        .execute()
}

data class DevIncome(
    val personId: PersonId,
    val id: IncomeId = IncomeId(UUID.randomUUID()),
    val validFrom: LocalDate = LocalDate.of(2019, 1, 1),
    val validTo: LocalDate? = null,
    @Json val data: Map<String, IncomeValue> = mapOf(),
    val effect: IncomeEffect = IncomeEffect.MAX_FEE_ACCEPTED,
    val isEntrepreneur: Boolean = false,
    val modifiedAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val modifiedBy: EvakaUserId,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevIncome): IncomeId = createUpdate {
    sql(
        """
INSERT INTO income (id, person_id, valid_from, valid_to, data, effect, is_entrepreneur, created_at, created_by, modified_at, modified_by)
VALUES (${bind(row.id)}, ${bind(row.personId)}, ${bind(row.validFrom)}, ${bind(row.validTo)}, ${bindJson(row.data)}, ${bind(row.effect)}::income_effect, ${bind(row.isEntrepreneur)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

data class DevIncomeStatement(
    val id: IncomeStatementId = IncomeStatementId(UUID.randomUUID()),
    val createdAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val createdBy: EvakaUserId = AuthenticatedUser.SystemInternalUser.evakaUserId,
    val modifiedAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val modifiedBy: EvakaUserId = AuthenticatedUser.SystemInternalUser.evakaUserId,
    val personId: PersonId,
    val data: IncomeStatementBody,
    val status: IncomeStatementStatus = IncomeStatementStatus.SENT,
    val sentAt: HelsinkiDateTime? = HelsinkiDateTime.now(),
    val handlerId: EmployeeId? = null,
    val handledAt: HelsinkiDateTime? = null,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevIncomeStatement): IncomeStatementId {
    // insertion has complex bind logic, so workaround for reusing that
    val databaseGeneratedId =
        insertIncomeStatement(
            userId = row.createdBy,
            now = row.createdAt,
            personId = row.personId,
            body = row.data,
            draft = row.status == IncomeStatementStatus.DRAFT,
        )
    execute {
        sql(
            """
        UPDATE income_statement
        SET id = ${bind(row.id)},
            modified_at = ${bind(row.modifiedAt)},
            modified_by = ${bind(row.modifiedBy)},
            status = ${bind(row.status)},
            sent_at = ${bind(row.sentAt)},
            citizen_modified_at = ${bind(row.sentAt)},
            handler_id = ${bind(row.handlerId)},
            handled_at = ${bind(row.handledAt)}
        WHERE id = ${bind(databaseGeneratedId)}
    """,
        )
    }
    return row.id
}

data class DevFeeAlteration(
    val id: FeeAlterationId = FeeAlterationId(UUID.randomUUID()),
    val personId: PersonId,
    val type: FeeAlterationType,
    val amount: Double,
    val isAbsolute: Boolean,
    val validFrom: LocalDate,
    val validTo: LocalDate?,
    val notes: String = "",
    val modifiedBy: EvakaUserId,
    val modifiedAt: HelsinkiDateTime = HelsinkiDateTime.now(),
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevFeeAlteration): FeeAlterationId = createUpdate {
    sql(
        """
INSERT INTO fee_alteration (id, person_id, type, amount, is_absolute, valid_from, valid_to, notes, modified_at, modified_by)
VALUES (${bind(row.id)}, ${bind(row.personId)}, ${bind(row.type)}::fee_alteration_type, ${bind(row.amount)}, ${bind(row.isAbsolute)}, ${bind(row.validFrom)}, ${bind(row.validTo)}, ${bind(row.notes)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: FeeThresholds): FeeThresholdsId = createUpdate {
    sql(
        """
INSERT INTO fee_thresholds (valid_during, min_income_threshold_2, min_income_threshold_3, min_income_threshold_4, min_income_threshold_5, min_income_threshold_6, income_multiplier_2, income_multiplier_3, income_multiplier_4, income_multiplier_5, income_multiplier_6, max_income_threshold_2, max_income_threshold_3, max_income_threshold_4, max_income_threshold_5, max_income_threshold_6, income_threshold_increase_6_plus, sibling_discount_2, sibling_discount_2_plus, max_fee, min_fee, temporary_fee, temporary_fee_part_day, temporary_fee_sibling, temporary_fee_sibling_part_day)
VALUES (${bind(row.validDuring)}, ${bind(row.minIncomeThreshold2)}, ${bind(row.minIncomeThreshold3)}, ${bind(row.minIncomeThreshold4)}, ${bind(row.minIncomeThreshold5)}, ${bind(row.minIncomeThreshold6)}, ${bind(row.incomeMultiplier2)}, ${bind(row.incomeMultiplier3)}, ${bind(row.incomeMultiplier4)}, ${bind(row.incomeMultiplier5)}, ${bind(row.incomeMultiplier6)}, ${bind(row.maxIncomeThreshold2)}, ${bind(row.maxIncomeThreshold3)}, ${bind(row.maxIncomeThreshold4)}, ${bind(row.maxIncomeThreshold5)}, ${bind(row.maxIncomeThreshold6)}, ${bind(row.incomeThresholdIncrease6Plus)}, ${bind(row.siblingDiscount2)}, ${bind(row.siblingDiscount2Plus)}, ${bind(row.maxFee)}, ${bind(row.minFee)}, ${bind(row.temporaryFee)}, ${bind(row.temporaryFeePartDay)}, ${bind(row.temporaryFeeSibling)}, ${bind(row.temporaryFeeSiblingPartDay)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevDaycareGroup): GroupId = createUpdate {
    sql(
        """
INSERT INTO daycare_group (id, daycare_id, name, start_date, end_date, jamix_customer_number, aromi_customer_id, nekku_customer_number)
VALUES (${bind(row.id)}, ${bind(row.daycareId)}, ${bind(row.name)}, ${bind(row.startDate)}, ${bind(row.endDate)}, ${bind(row.jamixCustomerNumber)}, ${bind(row.aromiCustomerId)}, ${bind(row.nekkuCustomerNumber)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevDaycareGroupPlacement): GroupPlacementId = createUpdate {
    sql(
        """
INSERT INTO daycare_group_placement (id, daycare_placement_id, daycare_group_id, start_date, end_date)
VALUES (${bind(row.id)}, ${bind(row.daycarePlacementId)}, ${bind(row.daycareGroupId)}, ${bind(row.startDate)}, ${bind(row.endDate)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

fun Database.Transaction.insertPlacementWithGroup(
    childId: ChildId,
    unitId: DaycareId,
    groupId: GroupId,
    period: FiniteDateRange,
    type: PlacementType = PlacementType.DAYCARE,
    groupPeriod: FiniteDateRange = period,
): PlacementId {
    val placementId =
        insert(
            DevPlacement(
                type = type,
                childId = childId,
                unitId = unitId,
                startDate = period.start,
                endDate = period.end,
            ),
        )
    insert(
        DevDaycareGroupPlacement(
            daycarePlacementId = placementId,
            daycareGroupId = groupId,
            startDate = groupPeriod.start,
            endDate = groupPeriod.end,
        ),
    )
    return placementId
}

data class DevPlacementPlan(
    val id: PlacementPlanId = PlacementPlanId(UUID.randomUUID()),
    val applicationId: ApplicationId,
    val unitId: DaycareId,
    val type: PlacementType = PlacementType.DAYCARE,
    val startDate: LocalDate = LocalDate.of(2019, 1, 1),
    val endDate: LocalDate = LocalDate.of(2019, 12, 31),
    val preschoolDaycareStartDate: LocalDate? = null,
    val preschoolDaycareEndDate: LocalDate? = null,
    val updated: HelsinkiDateTime = HelsinkiDateTime.now(),
    val deleted: Boolean? = false,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevPlacementPlan): PlacementPlanId = createUpdate {
    sql(
        """
INSERT INTO placement_plan (id, unit_id, application_id, type, start_date, end_date, preschool_daycare_start_date, preschool_daycare_end_date, updated, deleted)
VALUES (${bind(row.id)}, ${bind(row.unitId)}, ${bind(row.applicationId)}, ${bind(row.type)}::placement_type, ${bind(row.startDate)}, ${bind(row.endDate)}, ${bind(row.preschoolDaycareStartDate)}, ${bind(row.preschoolDaycareEndDate)}, ${bind(row.updated)}, ${bind(row.deleted)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

data class DevPlacementDraft(
    val applicationId: ApplicationId,
    val unitId: DaycareId,
    val startDate: LocalDate,
    val createdAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val createdBy: EvakaUserId,
    val modifiedAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val modifiedBy: EvakaUserId,
)

fun Database.Transaction.insert(row: DevPlacementDraft) = createUpdate {
    sql(
        """
INSERT INTO placement_draft (application_id, unit_id, start_date, created_at, created_by, modified_at, modified_by)
VALUES (${bind(row.applicationId)}, ${bind(row.unitId)}, ${bind(row.startDate)}, ${bind(row.createdAt)}, ${bind(row.createdBy)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)})
""",
    )
}
    .updateExactlyOne()

data class TestDecision(
    val id: DecisionId? = DecisionId(UUID.randomUUID()),
    val createdBy: EvakaUserId,
    val sentDate: LocalDate = LocalDate.now(europeHelsinki),
    val unitId: DaycareId,
    val applicationId: ApplicationId,
    val type: DecisionType,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val status: DecisionStatus = DecisionStatus.PENDING,
    val requestedStartDate: LocalDate? = null,
    val resolvedBy: UUID? = null,
    val resolved: HelsinkiDateTime? = resolvedBy?.let {
        HelsinkiDateTime.from(Instant.ofEpochSecond(1546300800))
    }, // 2019-01-01 midnight
    val pendingDecisionEmailsSentCount: Int? = 0,
    val pendingDecisionEmailSent: HelsinkiDateTime? = null,
    val documentKey: String? = null,
    val genericReasoningId: DecisionGenericReasoningId? = null,
)

@IgnorableReturnValue
fun Database.Transaction.insertTestDecision(decision: TestDecision): DecisionId = createUpdate {
    sql(
        """
INSERT INTO decision (id, created_by, sent_date, unit_id, application_id, type, start_date, end_date, status, requested_start_date, resolved, resolved_by, pending_decision_emails_sent_count, pending_decision_email_sent, document_key, generic_reasoning_id)
VALUES (${bind(decision.id)}, ${bind(decision.createdBy)}, ${bind(decision.sentDate)}, ${bind(decision.unitId)}, ${bind(decision.applicationId)}, ${bind(decision.type)}, ${bind(decision.startDate)}, ${bind(decision.endDate)}, ${bind(decision.status)}, ${bind(decision.requestedStartDate)}, ${bind(decision.resolved)}, ${bind(decision.resolvedBy)}, ${bind(decision.pendingDecisionEmailsSentCount)}, ${bind(decision.pendingDecisionEmailSent)}, ${bind(decision.documentKey)}, ${bind(decision.genericReasoningId)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevAssistanceAction): AssistanceActionId = createUpdate {
    sql(
        """
INSERT INTO assistance_action (id, created_at, modified_at, modified_by, child_id, start_date, end_date, other_action)
VALUES (${bind(row.id)}, ${bind(row.createdAt)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.childId)}, ${bind(row.startDate)}, ${bind(row.endDate)}, ${bind(row.otherAction)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne<AssistanceActionId>()
    .also {
        val counts = insertAssistanceActionOptionRefs(it, row.actions)
        assert(counts.size == row.actions.size)
    }

fun Database.Transaction.insertTestStaffAttendance(
    id: StaffAttendanceId = StaffAttendanceId(UUID.randomUUID()),
    groupId: GroupId,
    date: LocalDate,
    count: Double,
) {
    createUpdate {
        sql(
            """
INSERT INTO staff_attendance (id, group_id, date, count)
VALUES (${bind(id)}, ${bind(groupId)}, ${bind(date)}, ${bind(count)})
""",
        )
    }
        .execute()
}

data class DevStaffAttendancePlan(
    val id: StaffAttendancePlanId = StaffAttendancePlanId(UUID.randomUUID()),
    val employeeId: EmployeeId,
    val type: StaffAttendanceType = StaffAttendanceType.PRESENT,
    val startTime: HelsinkiDateTime,
    val endTime: HelsinkiDateTime,
    val description: String? = null,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevStaffAttendancePlan): StaffAttendancePlanId = createUpdate {
    sql(
        """
INSERT INTO staff_attendance_plan (id, employee_id, type, start_time, end_time, description)
VALUES (${bind(row.id)}, ${bind(row.employeeId)}, ${bind(row.type)}, ${bind(row.startTime)}, ${bind(row.endTime)}, ${bind(row.description)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevStaffAttendance): StaffAttendanceRealtimeId = createUpdate {
    sql(
        """
INSERT INTO staff_attendance_realtime (id, employee_id, group_id, arrived, departed, occupancy_coefficient, type, departed_automatically, arrived_added_at, arrived_added_by, arrived_modified_at, arrived_modified_by, departed_added_at, departed_added_by, departed_modified_at, departed_modified_by)
VALUES (
    ${bind(row.id)},
    ${bind(row.employeeId)},
    ${bind(row.groupId)},
    ${bind(row.arrived)},
    ${bind(row.departed)},
    ${bind(row.occupancyCoefficient)},
    ${bind(row.type)},
    ${bind(row.departedAutomatically)},
    ${bind(row.modifiedAt)},
    ${bind(row.modifiedBy)},
    ${bind(row.modifiedAt)},
    ${bind(row.modifiedBy)},
    ${bind(row.modifiedAt.takeIf { row.departed != null })},
    ${bind(row.modifiedBy.takeIf { row.departed != null })},
    ${bind(row.modifiedAt.takeIf { row.departed != null })},
    ${bind(row.modifiedBy.takeIf { row.departed != null })}
)
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

fun Database.Transaction.insertTestChildAttendance(
    childId: ChildId,
    unitId: DaycareId,
    arrived: HelsinkiDateTime,
    departed: HelsinkiDateTime?,
    modifiedAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    modifiedBy: EvakaUserId = AuthenticatedUser.SystemInternalUser.evakaUserId,
) {
    val attendances: List<Triple<LocalDate, LocalTime, LocalTime?>> =
        if (departed == null) {
            listOf(Triple(arrived.toLocalDate(), arrived.toLocalTime(), null))
        } else {
            generateSequence(arrived.toLocalDate()) { it.plusDays(1) }
                .takeWhile { it <= departed.toLocalDate() }
                .map { date ->
                    Triple(
                        date,
                        if (arrived.toLocalDate() == date) arrived.toLocalTime()
                        else LocalTime.of(0, 0),
                        if (departed.toLocalDate() == date) departed.toLocalTime()
                        else LocalTime.of(23, 59),
                    )
                }
                .toList()
        }

    executeBatch(attendances) {
        sql(
            """
INSERT INTO child_attendance (child_id, unit_id, date, start_time, end_time, modified_at, modified_by, arrived_added_at, arrived_added_by, arrived_modified_at, arrived_modified_by, departed_added_at, departed_added_by, departed_modified_at, departed_modified_by)
VALUES (
    ${bind(childId)},
    ${bind(unitId)},
    ${bind { (date, _, _) -> date }},
    ${bind { (_, startTime, _) -> startTime.withSecond(0).withNano(0) }},
    ${bind { (_, _, endTime) -> endTime?.withSecond(0)?.withNano(0) }},
    ${bind(modifiedAt)},
    ${bind(modifiedBy)},
    ${bind(modifiedAt)},
    ${bind(modifiedBy)},
    ${bind(modifiedAt)},
    ${bind(modifiedBy)},
    ${bind { (_, _, endTime) -> modifiedAt.takeIf { endTime != null } }},
    ${bind { (_, _, endTime) -> modifiedBy.takeIf { endTime != null } }},
    ${bind { (_, _, endTime) -> modifiedAt.takeIf { endTime != null } }},
    ${bind { (_, _, endTime) -> modifiedBy.takeIf { endTime != null } }}
)
""",
        )
    }
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevBackupCare): BackupCareId = createUpdate {
    sql(
        """
INSERT INTO backup_care (id, created_at, created_by, modified_at, modified_by, child_id, unit_id, group_id, start_date, end_date)
VALUES (${bind(row.id)}, ${bind(row.createdAt)}, ${bind(row.createdBy)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.childId)}, ${bind(row.unitId)}, ${bind(row.groupId)}, ${bind(row.period.start)}, ${bind(row.period.end)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insertApplication(application: DevApplicationWithForm): ApplicationId {
    if (application.type == ApplicationType.CLUB) {
            ClubFormV0.fromForm2(application.form, false, false)
        } else {
            DaycareFormV0.fromForm2(application.form, application.type, false, false)
        }
        .let { document ->
            createUpdate {
                sql(
                    """
INSERT INTO application(
    id,
    type,
    sentdate,
    duedate,
    status,
    guardian_id,
    child_id,
    origin,
    checkedbyadmin,
    confidential,
    hidefromguardian,
    transferapplication,
    allow_other_guardian_access,
    document,
    created_at,
    created_by,
    modified_at,
    modified_by
)
VALUES (
    ${bind(application.id)},
    ${bind(application.type)},
    ${bind(application.sentDate)},
    ${bind(application.dueDate)},
    ${bind(application.status)}::application_status_type,
    ${bind(application.guardianId)},
    ${bind(application.childId)},
    ${bind(application.origin)}::application_origin_type,
    ${bind(application.checkedByAdmin)},
    ${bind(application.confidential)},
    ${bind(application.hideFromGuardian)},
    ${bind(application.transferApplication)},
    ${bind(application.allowOtherGuardianAccess)},
    ${bindJson(document)},
    ${bind(application.createdAt)},
    ${bind(application.createdBy)},
    ${bind(application.modifiedAt)},
    ${bind(application.modifiedBy)}
)
""",
                )
            }
                .execute()
        }

    return application.id
}

data class DevFamilyContact(
    val id: UUID,
    val childId: ChildId,
    val contactPersonId: PersonId,
    val priority: Int,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevFamilyContact): FamilyContactId = createUpdate {
    sql(
        """
INSERT INTO family_contact (id, child_id, contact_person_id, priority)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.contactPersonId)}, ${bind(row.priority)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

data class DevBackupPickup(
    val id: BackupPickupId,
    val childId: ChildId,
    val name: String,
    val phone: String,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevBackupPickup): BackupPickupId = createUpdate {
    sql(
        """
INSERT INTO backup_pickup (id, child_id, name, phone)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.name)}, ${bind(row.phone)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

data class DevFridgeChild(
    val id: ParentshipId = ParentshipId(UUID.randomUUID()),
    val childId: ChildId,
    val headOfChild: PersonId,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val conflict: Boolean = false,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevFridgeChild): ParentshipId = createUpdate {
    sql(
        """
INSERT INTO fridge_child (id, child_id, head_of_child, start_date, end_date, conflict, create_source, created_by_user, created_by_application, modify_source, modified_by_user, modified_at)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.headOfChild)}, ${bind(row.startDate)}, ${bind(row.endDate)}, ${bind(row.conflict)}, NULL, NULL, NULL, NULL, NULL, NULL)
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

data class DevFridgePartner(
    val partnershipId: PartnershipId,
    val indx: Int,
    val otherIndx: Int,
    val personId: PersonId,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val createdAt: HelsinkiDateTime,
    val conflict: Boolean = false,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevFridgePartner): PartnershipId = createUpdate {
    sql(
        """
INSERT INTO fridge_partner (partnership_id, indx, other_indx, person_id, start_date, end_date, created_at, conflict)
VALUES (${bind(row.partnershipId)}, ${bind(row.indx)}, ${bind(row.otherIndx)}, ${bind(row.personId)}, ${bind(row.startDate)}, ${bind(row.endDate)}, ${bind(row.createdAt)}, ${bind(row.conflict)})
RETURNING partnership_id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

data class DevFridgePartnership(
    val id: PartnershipId = PartnershipId(UUID.randomUUID()),
    val first: PersonId,
    val second: PersonId,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val createdAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val conflict: Boolean = false,
)

@IgnorableReturnValue
fun Database.Transaction.insert(partnership: DevFridgePartnership): PartnershipId =
    insert(
            DevFridgePartner(
                partnership.id,
                indx = 1,
                otherIndx = 2,
                personId = partnership.first,
                startDate = partnership.startDate,
                endDate = partnership.endDate,
                createdAt = partnership.createdAt,
                conflict = partnership.conflict,
            ),
        )
        .also {
            insert(
                DevFridgePartner(
                    partnership.id,
                    indx = 2,
                    otherIndx = 1,
                    personId = partnership.second,
                    startDate = partnership.startDate,
                    endDate = partnership.endDate,
                    createdAt = partnership.createdAt,
                    conflict = partnership.conflict,
                ),
            )
        }

data class DevEmployeePin(
    val id: UUID = UUID.randomUUID(),
    val userId: EmployeeId? = null,
    val employeeExternalId: String? = null,
    val pin: String,
    val locked: Boolean = false,
)

data class DevFosterParent(
    val id: FosterParentId = FosterParentId(UUID.randomUUID()),
    val childId: ChildId,
    val parentId: PersonId,
    val validDuring: DateRange,
    val modifiedAt: HelsinkiDateTime,
    val modifiedBy: EvakaUserId,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevFosterParent): FosterParentId = createUpdate {
    sql(
        """
INSERT INTO foster_parent (id, child_id, parent_id, valid_during, created_at, created_by, modified_at, modified_by)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.parentId)}, ${bind(row.validDuring)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevEmployeePin): EmployeePinId = createUpdate {
    sql(
        """
INSERT INTO employee_pin (id, user_id, pin, locked)
VALUES (${bind(row.id)}, ${bind(row.userId)}, ${bind(row.pin)}, ${bind(row.locked)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

fun Database.Transaction.getEmployeeIdByExternalId(externalId: String) = createQuery {
    sql("SELECT id FROM employee WHERE external_id = ${bind(externalId)}")
}
    .exactlyOne<EmployeeId>()

fun Database.Transaction.insert(row: DevDaycareGroupAcl) {
    createUpdate {
        sql(
            """
INSERT INTO daycare_group_acl (daycare_group_id, employee_id, created, updated)
VALUES (${bind(row.groupId)}, ${bind(row.employeeId)}, ${bind(row.created)}, ${bind(row.updated)})
""",
        )
    }
        .execute()
}

data class DevPedagogicalDocument(
    val id: PedagogicalDocumentId,
    val childId: ChildId,
    val description: String,
    val createdAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val createdBy: EvakaUserId = AuthenticatedUser.SystemInternalUser.evakaUserId,
    val modifiedAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val modifiedBy: EvakaUserId = AuthenticatedUser.SystemInternalUser.evakaUserId,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevPedagogicalDocument): PedagogicalDocumentId = createUpdate {
    sql(
        """
INSERT INTO pedagogical_document (id, child_id, description, created_at, created_by, modified_at, modified_by)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.description)}, ${bind(row.createdAt)}, ${bind(row.createdBy)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

data class DevReservation(
    val id: AttendanceReservationId = AttendanceReservationId(UUID.randomUUID()),
    val childId: ChildId,
    val date: LocalDate,
    val startTime: LocalTime?,
    val endTime: LocalTime?,
    val createdAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val createdBy: EvakaUserId,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevReservation): AttendanceReservationId = createUpdate {
    sql(
        """
INSERT INTO attendance_reservation (id, child_id, date, start_time, end_time, created_at, created_by)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.date)}, ${bind(row.startTime)}, ${bind(row.endTime)}, ${bind(row.createdAt)}, ${bind(row.createdBy)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

data class DevInvoice(
    val id: InvoiceId = InvoiceId(UUID.randomUUID()),
    val status: InvoiceStatus = InvoiceStatus.SENT,
    val number: Long? = Math.random().times(1000000).toLong(),
    val invoiceDate: LocalDate = LocalDate.of(2019, 2, 14),
    val dueDate: LocalDate = LocalDate.of(2019, 2, 28),
    val periodStart: LocalDate = LocalDate.of(2019, 1, 1),
    val periodEnd: LocalDate = LocalDate.of(2019, 1, 31),
    val headOfFamilyId: PersonId,
    val createdAt: HelsinkiDateTime? =
        HelsinkiDateTime.of(LocalDate.of(2019, 2, 14), LocalTime.of(12, 0)),
    val sentAt: HelsinkiDateTime? =
        HelsinkiDateTime.of(LocalDate.of(2019, 2, 14), LocalTime.of(13, 0)),
    val sentBy: EvakaUserId? = AuthenticatedUser.SystemInternalUser.evakaUserId,
    val codebtor: PersonId? = null,
    val areaId: AreaId,
    val revisionNumber: Int = 0,
    val replacedInvoiceId: InvoiceId? = null,
    val rows: List<DevInvoiceRow> = emptyList(),
)

data class DevInvoiceRow(
    val id: InvoiceRowId = InvoiceRowId(UUID.randomUUID()),
    val childId: PersonId,
    val unitId: DaycareId,
    val amount: Int = 1,
    val unitPrice: Int = 28900,
    val periodStart: LocalDate = LocalDate.of(2019, 1, 1),
    val periodEnd: LocalDate = LocalDate.of(2019, 1, 31),
    val product: ProductKey = ProductKey("DAYCARE"),
    val description: String = "",
    val correctionId: InvoiceCorrectionId? = null,
    val idx: Int? = null,
)

@IgnorableReturnValue
fun Database.Transaction.insert(invoice: DevInvoice): InvoiceId {
    execute {
        sql(
            """
INSERT INTO invoice (id, status, revision_number, number, invoice_date, due_date, print_date, period_start, period_end, head_of_family, sent_at, sent_by, created_at, codebtor, area_id, replaced_invoice_id) 
VALUES (${bind(invoice.id)}, ${bind(invoice.status)}, ${bind(invoice.revisionNumber)}, ${bind(invoice.number)}, ${bind(invoice.invoiceDate)}, ${bind(invoice.dueDate)}, NULL, ${bind(invoice.periodStart)}, ${bind(invoice.periodEnd)}, ${bind(invoice.headOfFamilyId)}, ${bind(invoice.sentAt)}, ${bind(invoice.sentBy)}, ${bind(invoice.createdAt)}, ${bind(invoice.codebtor)}, ${bind(invoice.areaId)}, ${bind(invoice.replacedInvoiceId)})
""",
        )
    }
    invoice.rows.forEachIndexed { idx, row ->
        execute {
            sql(
                """
INSERT INTO invoice_row (id, invoice_id, child, amount, unit_price, price, period_start, period_end, product, saved_cost_center, saved_sub_cost_center, description, unit_id, correction_id, idx) 
VALUES (${bind(row.id)}, ${bind(invoice.id)}, ${bind(row.childId)}, ${bind(row.amount)}, ${bind(row.unitPrice)}, ${bind(row.amount * row.unitPrice)}, ${bind(row.periodStart)}, ${bind(row.periodEnd)}, ${bind(row.product)}, NULL, NULL, ${bind(row.description)}, ${bind(row.unitId)}, ${bind(row.correctionId)}, ${bind(row.idx ?: idx)})
""",
            )
        }
    }
    return invoice.id
}

@IgnorableReturnValue
fun Database.Transaction.insert(invoices: List<DevInvoice>): List<InvoiceId> {
    invoices.forEach { insert(it) }
    return invoices.map { it.id }
}

data class DevInvoicedFeeDecision(val invoiceId: InvoiceId, val feeDecisionId: FeeDecisionId)

fun Database.Transaction.insert(row: DevInvoicedFeeDecision) {
    execute {
        sql(
            """
INSERT INTO invoiced_fee_decision (invoice_id, fee_decision_id)
VALUES (${bind(row.invoiceId)}, ${bind(row.feeDecisionId)})
""",
        )
    }
}

data class DevInvoiceCorrection(
    val id: InvoiceCorrectionId = InvoiceCorrectionId(UUID.randomUUID()),
    val targetMonth: YearMonth?,
    val headOfFamilyId: PersonId,
    val childId: ChildId,
    val unitId: DaycareId,
    val product: ProductKey,
    val period: FiniteDateRange,
    val amount: Int,
    val unitPrice: Int,
    val description: String,
    val note: String,
    val createdAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val createdBy: EvakaUserId = AuthenticatedUser.SystemInternalUser.evakaUserId,
    val modifiedAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val modifiedBy: EvakaUserId = AuthenticatedUser.SystemInternalUser.evakaUserId,
)

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevInvoiceCorrection): InvoiceCorrectionId = createUpdate {
    sql(
        """
INSERT INTO invoice_correction (id, target_month, head_of_family_id, child_id, unit_id, product, period, amount, unit_price, description, note, created_at, created_by, modified_at, modified_by)
VALUES (${bind(row.id)}, ${bind(row.targetMonth)}, ${bind(row.headOfFamilyId)}, ${bind(row.childId)}, ${bind(row.unitId)}, ${bind(row.product)}, ${bind(row.period)}, ${bind(row.amount)}, ${bind(row.unitPrice)}, ${bind(row.description)}, ${bind(row.note)}, ${bind(row.createdAt)}, ${bind(row.createdBy)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevPayment): PaymentId = createUpdate {
    sql(
        """
INSERT INTO payment (id, unit_id, unit_name, unit_business_id, unit_iban, unit_provider_id, unit_partner_code, period, number, amount, status, payment_date, due_date, sent_at, sent_by)
VALUES (${bind(row.id)}, ${bind(row.unitId)}, ${bind(row.unitName)}, ${bind(row.unitBusinessId)}, ${bind(row.unitIban)}, ${bind(row.unitProviderId)}, ${bind(row.unitPartnerCode)}, ${bind(row.period)}, ${bind(row.number)}, ${bind(row.amount)}, ${bind(row.status)}, ${bind(row.paymentDate)}, ${bind(row.dueDate)}, ${bind(row.sentAt)}, ${bind(row.sentBy)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevCalendarEvent): CalendarEventId = createUpdate {
    sql(
        """
INSERT INTO calendar_event (id, title, description, period, created_at, created_by, modified_at, modified_by, content_modified_at, content_modified_by, event_type, nekku_unordered_meals)
VALUES (${bind(row.id)}, ${bind(row.title)}, ${bind(row.description)}, ${bind(row.period)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.eventType)}, ${bind(row.nekkuUnorderedMeals)}::nekku_product_meal_time[])
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevCalendarEventAttendee): CalendarEventAttendeeId =
    createUpdate {
        sql(
            """
INSERT INTO calendar_event_attendee (id, calendar_event_id, unit_id, group_id, child_id)
VALUES (${bind(row.id)}, ${bind(row.calendarEventId)}, ${bind(row.unitId)}, ${bind(row.groupId)}, ${bind(row.childId)})
RETURNING id
""",
        )
    }
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevCalendarEventTime): CalendarEventTimeId = createUpdate {
    sql(
        """
INSERT INTO calendar_event_time (id, date, calendar_event_id, start_time, end_time, child_id, created_at, created_by, updated_at, modified_at, modified_by)
VALUES (${bind(row.id)}, ${bind(row.date)}, ${bind(row.calendarEventId)}, ${bind(row.start)}, ${bind(row.end)},
${bind(row.childId)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.modifiedAt)},
${bind(row.modifiedAt)}, ${bind(row.modifiedBy)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevDailyServiceTimes): DailyServiceTimesId = createUpdate {
    sql(
        """
INSERT INTO daily_service_time (id, child_id, type, validity_period, regular_times, monday_times, tuesday_times, wednesday_times, thursday_times, friday_times, saturday_times, sunday_times)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.type)}, ${bind(row.validityPeriod)}, ${bind(row.regularTimes)}, ${bind(row.mondayTimes)}, ${bind(row.tuesdayTimes)}, ${bind(row.wednesdayTimes)}, ${bind(row.thursdayTimes)}, ${bind(row.fridayTimes)}, ${bind(row.saturdayTimes)}, ${bind(row.sundayTimes)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

fun Database.Transaction.insert(row: DevGuardian) {
    createUpdate {
        sql(
            """
INSERT INTO guardian (guardian_id, child_id)
VALUES (${bind(row.guardianId)}, ${bind(row.childId)})
ON CONFLICT (guardian_id, child_id) DO NOTHING
""",
        )
    }
        .execute()
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevAbsence): AbsenceId = createUpdate {
    sql(
        """
INSERT INTO absence (id, child_id, date, absence_type, modified_at, modified_by, category, questionnaire_id)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.date)}, ${bind(row.absenceType)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.absenceCategory)}, ${bind(row.questionnaireId)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevDaycareCaretaker): DaycareCaretakerId = createUpdate {
    sql(
        """
INSERT INTO daycare_caretaker (id, group_id, amount, start_date, end_date)
VALUES (${bind(row.id)}, ${bind(row.groupId)}, ${bind(row.amount)}, ${bind(row.startDate)}, ${bind(row.endDate)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevDocumentProcess): DocumentProcessId = createUpdate {
    sql(
        """
INSERT INTO document_process (id, name, language, process_definition_number, archive_duration_months, placement_types, archive_externally, published)
VALUES (${bind(row.id)}, ${bind(row.name)}, ${bind(row.language)}, ${bind(row.processDefinitionNumber)}, ${bind(row.archiveDurationMonths)}, ${bind(row.placementTypes)}, ${bind(row.archiveExternally)}, ${bind(row.published)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevDocumentTemplate): DocumentTemplateId {
    val processId =
        row.processId
            ?: row.processDefinitionNumber?.let { processDefinitionNumber ->
                insert(
                    DevDocumentProcess(
                        name = row.name,
                        language = row.language,
                        processDefinitionNumber = processDefinitionNumber,
                        archiveDurationMonths = row.archiveDurationMonths ?: 120,
                        placementTypes = row.placementTypes,
                        archiveExternally = row.archiveExternally,
                        published = true,
                    ),
                )
            }
    // the step is created on first use, so fixtures only need to give the step number
    val processStepId: DocumentProcessStepId? = processId?.let {
        createQuery {
            sql(
                """
INSERT INTO document_process_step (process_id, step_number, type, document_short_name)
VALUES (${bind(it)}, ${bind(row.processStep ?: 1)}, ${bind(row.type)}, 'asiakirja')
ON CONFLICT (process_id, step_number) DO UPDATE SET process_id = excluded.process_id
RETURNING id
""",
            )
        }
            .exactlyOne()
    }
    return createUpdate {
        sql(
            """
INSERT INTO document_template (id, name, type, placement_types, language, process_id, process_step_id, confidential, confidentiality_duration_years, confidentiality_basis, legal_basis, validity, published, end_decision_when_unit_changes, deletion_retention_days, deletion_retention_basis, content)
VALUES (${bind(row.id)}, ${bind(row.name)}, ${bind(row.type)}, ${bind(row.placementTypes.takeIf { processId == null })}, ${bind(row.language.takeIf { processId == null })}, ${bind(processId)}, ${bind(processStepId)}, ${bind(row.confidentiality != null)}, ${bind(row.confidentiality?.durationYears)}, ${bind(row.confidentiality?.basis)}, ${bind(row.legalBasis)}, ${bind(row.validity)}, ${bind(row.published)}, ${bind(row.endDecisionWhenUnitChanges)}, ${bind(row.deletionRetentionDays)}, ${bind(row.deletionRetentionBasis)}, ${bind(row.content)})
""",
        )
    }
        .executeAndReturnGeneratedKeys()
        .exactlyOne()
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevChildDocument): ChildDocumentId {
    val type = createQuery {
        sql("SELECT type FROM document_template WHERE id = ${bind(row.templateId)}")
    }
        .exactlyOne<ChildDocumentType>()

    val decisionId = row.decision?.let { insert(it) }

    val documentId = createUpdate {
        sql(
            """
INSERT INTO child_document (id, created_at, created_by, type, status, child_id, template_id, content, modified_at, modified_by, status_modified_at, content_locked_at, content_locked_by, answered_at, answered_by, process_id, decision_maker, decision_id)
VALUES (${bind(row.id)}, ${if (row.createdAt != null) bind(row.createdAt) else insertDefault()}, ${bind(row.createdBy)}, ${bind(type)}, ${bind(row.status)}, ${bind(row.childId)}, ${bind(row.templateId)}, ${bind(row.content)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.statusModifiedAt ?: row.modifiedAt)}, ${bind(row.contentLockedAt)}, ${bind(row.contentLockedBy)}, ${bind(row.answeredAt)}, ${bind(row.answeredBy)}, ${bind(row.processId)}, ${bind(row.decisionMaker)}, ${bind(decisionId)})
""",
        )
    }
        .executeAndReturnGeneratedKeys()
        .exactlyOne<ChildDocumentId>()

    // Insert published versions
    row.publishedVersions.forEach { version ->
        createUpdate {
            sql(
                """
INSERT INTO child_document_published_version (child_document_id, version_number, created_at, created_by, published_content, document_key)
VALUES (${bind(documentId)}, ${bind(version.versionNumber)}, ${bind(version.createdAt)}, ${bind(version.createdBy)}, ${bind(version.publishedContent)}, ${bind(version.documentKey)})
""",
            )
        }
            .execute()
    }

    return documentId
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevChildDocumentDecision): ChildDocumentDecisionId {
    return createUpdate {
        sql(
            """
INSERT INTO child_document_decision (id, created_at, created_by, modified_at, modified_by, status, valid_from, valid_to, daycare_id) 
VALUES (${bind(row.id)}, ${bind(row.createdAt)}, ${bind(row.createdBy)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy)}, ${bind(row.status)}, ${bind(row.validity?.start)}, ${bind(row.validity?.end)}, ${bind(row.daycareId)})
""",
        )
    }
        .executeAndReturnGeneratedKeys()
        .exactlyOne()
}

fun Database.Transaction.updateDaycareOperationTimes(
    daycareId: DaycareId,
    operationTimes: List<TimeRange>,
) = createUpdate {
    sql(
        "UPDATE daycare SET operation_times = ${bind(operationTimes)} WHERE id = ${bind(daycareId)}",
    )
}
    .execute()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevAssistanceFactor): AssistanceFactorId = createUpdate {
    sql(
        """
INSERT INTO assistance_factor (id, child_id, valid_during, capacity_factor, modified_at, modified_by)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.validDuring)}, ${bind(row.capacityFactor)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy.id)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevDaycareAssistance): DaycareAssistanceId = createUpdate {
    sql(
        """
INSERT INTO daycare_assistance (id, child_id, valid_during, level, modified, modified_by)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.validDuring)}, ${bind(row.level)}, ${bind(row.modified)}, ${bind(row.modifiedBy.id)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevPreschoolAssistance): PreschoolAssistanceId = createUpdate {
    sql(
        """
INSERT INTO preschool_assistance (id, child_id, valid_during, level, modified, modified_by)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.validDuring)}, ${bind(row.level)}, ${bind(row.modified)}, ${bind(row.modifiedBy.id)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevOtherAssistanceMeasure): OtherAssistanceMeasureId =
    createUpdate {
        sql(
            """
INSERT INTO other_assistance_measure (id, child_id, valid_during, type, modified, modified_by)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.validDuring)}, ${bind(row.type)}, ${bind(row.modified)}, ${bind(row.modifiedBy.id)})
""",
        )
    }
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevServiceNeed): ServiceNeedId = createUpdate {
    sql(
        """
INSERT INTO service_need (id, option_id, placement_id, start_date, end_date, shift_care, part_week, confirmed_by, confirmed_at)
VALUES (${bind(row.id)}, ${bind(row.optionId)}, ${bind(row.placementId)}, ${bind(row.startDate)}, ${bind(row.endDate)}, ${bind(row.shiftCare)}, ${bind(row.partWeek)}, ${bind(row.confirmedBy)}, ${bind(row.confirmedAt)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevServiceApplication): ServiceApplicationId = createUpdate {
    sql(
        """
INSERT INTO service_application (id, sent_at, person_id, child_id, start_date, service_need_option_id, additional_info, decision_status, decided_by, decided_at, rejected_reason) 
VALUES (${bind(row.id)}, ${bind(row.sentAt)}, ${bind(row.personId)}, ${bind(row.childId)}, ${bind(row.startDate)}, ${bind(row.serviceNeedOptionId)}, ${bind(row.additionalInfo)}, ${bind(row.decisionStatus)}, ${bind(row.decidedBy)}, ${bind(row.decidedAt)}, ${bind(row.rejectedReason)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevChildAttendance): ChildAttendanceId = createUpdate {
    sql(
        """
INSERT INTO child_attendance (child_id, unit_id, date, start_time, end_time, modified_at, modified_by, arrived_added_at, arrived_added_by, arrived_modified_at, arrived_modified_by, departed_added_at, departed_added_by, departed_modified_at, departed_modified_by)
VALUES (
    ${bind(row.childId)},
    ${bind(row.unitId)},
    ${bind(row.date)},
    ${bind(row.arrived)},
    ${bind(row.departed)},
    ${bind(row.modifiedAt)},
    ${bind(row.modifiedBy)},
    ${bind(row.arrivedAddedAt)},
    ${bind(row.arrivedAddedBy)},
    ${bind(row.arrivedModifiedAt)},
    ${bind(row.arrivedModifiedBy)},
    ${bind(row.departedAddedAt)},
    ${bind(row.departedAddedBy)},
    ${bind(row.departedModifiedAt)},
    ${bind(row.departedModifiedBy)}
)
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevPreschoolTerm): PreschoolTermId = createUpdate {
    sql(
        """
INSERT INTO preschool_term (id, finnish_preschool, swedish_preschool, extended_term, application_period, term_breaks) 
VALUES (${bind(row.id)}, ${bind(row.finnishPreschool)}, ${bind(row.swedishPreschool)}, ${bind(row.extendedTerm)}, ${bind(row.applicationPeriod)}, ${bind(row.termBreaks)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevMessageThreadFolder): MessageThreadFolderId = createUpdate {
    sql(
        """
INSERT INTO message_thread_folder (id, owner_id, name) 
VALUES (${bind(row.id)}, ${bind(row.owner)}, ${bind(row.name)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

fun Database.Transaction.insert(row: ClubTerm) = execute {
    sql(
        """
INSERT INTO club_term (id, term, application_period, term_breaks)
VALUES (${bind(row.id)}, ${bind(row.term)}, ${bind(row.applicationPeriod)}, ${bind(row.termBreaks)})
""",
    )
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevClubTerm): ClubTermId = createUpdate {
    sql(
        """
INSERT INTO club_term (id, term, application_period, term_breaks) 
VALUES (${bind(row.id)}, ${bind(row.term)}, ${bind(row.applicationPeriod)}, ${bind(row.termBreaks)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevAssistanceActionOption): AssistanceActionOptionId =
    createUpdate {
        sql(
            """
INSERT INTO assistance_action_option(id, value, name_fi, name_sv, description_fi, description_sv, category, display_order, valid_from, valid_to)
VALUES (${bind(row.id)}, ${bind(row.value)}, ${bind(row.nameFi)}, ${bind(row.nameSv)}, ${bind(row.descriptionFi)}, ${bind(row.descriptionSv)}, ${bind(row.category)}, ${bind(row.displayOrder)}, ${bind(row.validFrom)}, ${bind(row.validTo)})        
""",
        )
    }
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(
    row: DevAssistanceNeedVoucherCoefficient,
): AssistanceNeedVoucherCoefficientId = createUpdate {
    sql(
        """     
INSERT INTO assistance_need_voucher_coefficient(id, child_id, validity_period, coefficient, modified_at, modified_by)
VALUES (${bind(row.id)}, ${bind(row.childId)}, ${bind(row.validityPeriod)}, ${bind(row.coefficient)}, ${bind(row.modifiedAt)}, ${bind(row.modifiedBy.id)})
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne()

@IgnorableReturnValue
fun Database.Transaction.insert(decision: DevFeeDecision): FeeDecisionId {
    return createUpdate {
        sql(
            """
INSERT INTO fee_decision (
    id,
    status,
    valid_during,
    decision_type,
    head_of_family_id,
    head_of_family_income,
    partner_id,
    partner_income,
    family_size,
    fee_thresholds,
    decision_number,
    document_key,
    approved_at,
    approved_by_id,
    decision_handler_id,
    sent_at,
    cancelled_at,
    total_fee,
    difference,
    process_id
) VALUES (
    ${bind(decision.id)},
    ${bind(decision.status)},
    ${bind(decision.validDuring)},
    ${bind(decision.decisionType)},
    ${bind(decision.headOfFamilyId)},
    ${bindJson(decision.headOfFamilyIncome)},
    ${bind(decision.partnerId)},
    ${bindJson(decision.partnerIncome)},
    ${bind(decision.familySize)},
    ${bindJson(decision.feeThresholds)},
    ${bind(decision.decisionNumber)},
    ${bind(decision.documentKey)},
    ${bind(decision.approvedAt)},
    ${bind(decision.approvedById)},
    ${bind(decision.decisionHandlerId)},
    ${bind(decision.sentAt)},
    ${bind(decision.cancelledAt)},
    ${bind(decision.totalFee)},
    ${bind(decision.difference)},
    ${bind(decision.processId)}
)
RETURNING id
""",
        )
    }
        .executeAndReturnGeneratedKeys()
        .exactlyOne()
}

fun Database.Transaction.insert(feeDecisionChild: DevFeeDecisionChild) {
    createUpdate {
        sql(
            """
INSERT INTO fee_decision_child (
    id,
    fee_decision_id,
    child_id,
    child_date_of_birth,
    sibling_discount,
    placement_unit_id,
    placement_type,
    service_need_fee_coefficient,
    service_need_description_fi,
    service_need_description_sv,
    base_fee,
    fee,
    fee_alterations,
    final_fee,
    service_need_missing,
    service_need_contract_days_per_month,
    child_income,
    service_need_option_id
) VALUES (
    ${bind(feeDecisionChild.id)},
    ${bind(feeDecisionChild.feeDecisionId)},
    ${bind(feeDecisionChild.childId)},
    ${bind(feeDecisionChild.childDateOfBirth)},
    ${bind(feeDecisionChild.siblingDiscount)},
    ${bind(feeDecisionChild.placementUnitId)},
    ${bind(feeDecisionChild.placementType)},
    ${bind(feeDecisionChild.serviceNeedFeeCoefficient)},
    ${bind(feeDecisionChild.serviceNeedDescriptionFi)},
    ${bind(feeDecisionChild.serviceNeedDescriptionSv)},
    ${bind(feeDecisionChild.baseFee)},
    ${bind(feeDecisionChild.fee)},
    ${bindJson(feeDecisionChild.feeAlterations)},
    ${bind(feeDecisionChild.finalFee)},
    ${bind(feeDecisionChild.serviceNeedMissing)},
    ${bind(feeDecisionChild.serviceNeedContractDaysPerMonth)},
    ${bindJson(feeDecisionChild.childIncome)},
    ${bind(feeDecisionChild.serviceNeedOptionId)}
)
""",
        )
    }
        .execute()
}

@IgnorableReturnValue
fun Database.Transaction.insert(decision: DevVoucherValueDecision): VoucherValueDecisionId {
    return createUpdate {
        sql(
            """
INSERT INTO voucher_value_decision (
    id,
    status,
    valid_from,
    valid_to,
    decision_number,
    head_of_family_id,
    partner_id,
    head_of_family_income,
    partner_income,
    family_size,
    fee_thresholds,
    document_key,
    approved_by,
    approved_at,
    sent_at,
    cancelled_at,
    decision_handler,
    child_id,
    child_date_of_birth,
    base_co_payment,
    sibling_discount,
    placement_unit_id,
    placement_type,
    co_payment,
    fee_alterations,
    base_value,
    voucher_value,
    final_co_payment,
    service_need_fee_coefficient,
    service_need_voucher_value_coefficient,
    service_need_fee_description_fi,
    service_need_fee_description_sv,
    service_need_voucher_value_description_fi,
    service_need_voucher_value_description_sv,
    assistance_need_coefficient,
    decision_type,
    annulled_at,
    validity_updated_at,
    child_income,
    difference,
    service_need_missing,
    process_id
) VALUES (
    ${bind(decision.id)},
    ${bind(decision.status)},
    ${bind(decision.validFrom)},
    ${bind(decision.validTo)},
    ${bind(decision.decisionNumber)},
    ${bind(decision.headOfFamilyId)},
    ${bind(decision.partnerId)},
    ${bindJson(decision.headOfFamilyIncome)},
    ${bindJson(decision.partnerIncome)},
    ${bind(decision.familySize)},
    ${bindJson(decision.feeThresholds)},
    ${bind(decision.documentKey)},
    ${bind(decision.approvedBy)},
    ${bind(decision.approvedAt)},
    ${bind(decision.sentAt)},
    ${bind(decision.cancelledAt)},
    ${bind(decision.decisionHandlerId)},
    ${bind(decision.childId)},
    ${bind(decision.childDateOfBirth)},
    ${bind(decision.baseCoPayment)},
    ${bind(decision.siblingDiscount)},
    ${bind(decision.placementUnitId)},
    ${bind(decision.placementType)},
    ${bind(decision.coPayment)},
    ${bindJson(decision.feeAlterations)},
    ${bind(decision.baseValue)},
    ${bind(decision.voucherValue)},
    ${bind(decision.finalCoPayment)},
    ${bind(decision.serviceNeedFeeCoefficient)},
    ${bind(decision.serviceNeedVoucherValueCoefficient)},
    ${bind(decision.serviceNeedFeeDescriptionFi)},
    ${bind(decision.serviceNeedFeeDescriptionSv)},
    ${bind(decision.serviceNeedVoucherValueDescriptionFi)},
    ${bind(decision.serviceNeedVoucherValueDescriptionSv)},
    ${bind(decision.assistanceNeedCoefficient)},
    ${bind(decision.decisionType)},
    ${bind(decision.annulledAt)},
    ${bind(decision.validityUpdatedAt)},
    ${bindJson(decision.childIncome)},
    ${bind(decision.difference)},
    ${bind(decision.serviceNeedMissing)},
    ${bind(decision.processId)}
)
RETURNING id
""",
        )
    }
        .executeAndReturnGeneratedKeys()
        .exactlyOne()
}

fun Database.Transaction.insert(fee: ServiceNeedOptionFee) {
    execute {
        sql(
            """
INSERT INTO service_need_option_fee (service_need_option_id, validity, base_fee, sibling_discount_2, sibling_fee_2, sibling_discount_2_plus, sibling_fee_2_plus)
VALUES (${bind(fee.serviceNeedOptionId)}, ${bind(fee.validity)}, ${bind(fee.baseFee)}, ${bind(fee.siblingDiscount2)}, ${bind(fee.siblingFee2)}, ${bind(fee.siblingDiscount2Plus)}, ${bind(fee.siblingFee2Plus)})
""",
        )
    }
}

fun Database.Transaction.insert(sn: ServiceNeedOption) {
    execute {
        sql(
            """
INSERT INTO service_need_option (id, name_fi, name_sv, name_en, valid_placement_type, default_option, fee_coefficient, occupancy_coefficient, occupancy_coefficient_under_3y, realized_occupancy_coefficient, realized_occupancy_coefficient_under_3y, daycare_hours_per_week, contract_days_per_month, daycare_hours_per_month, part_day, part_week, fee_description_fi, fee_description_sv, voucher_value_description_fi, voucher_value_description_sv, valid_from, valid_to, show_for_citizen)
VALUES (${bind(sn.id)}, ${bind(sn.nameFi)}, ${bind(sn.nameSv)}, ${bind(sn.nameEn)}, ${bind(sn.validPlacementType)}, ${bind(sn.defaultOption)}, ${bind(sn.feeCoefficient)}, ${bind(sn.occupancyCoefficient)}, ${bind(sn.occupancyCoefficientUnder3y)}, ${bind(sn.realizedOccupancyCoefficient)}, ${bind(sn.realizedOccupancyCoefficientUnder3y)}, ${bind(sn.daycareHoursPerWeek)}, ${bind(sn.contractDaysPerMonth)}, ${bind(sn.daycareHoursPerMonth)}, ${bind(sn.partDay)}, ${bind(sn.partWeek)}, ${bind(sn.feeDescriptionFi)}, ${bind(sn.feeDescriptionSv)}, ${bind(sn.voucherValueDescriptionFi)}, ${bind(sn.voucherValueDescriptionSv)}, ${bind(sn.validFrom)}, ${bind(sn.validTo)}, ${bind(sn.showForCitizen)})
""",
        )
    }
}

data class DevCitizenUser(
    val id: PersonId,
    val username: String,
    val usernameUpdatedAt: HelsinkiDateTime,
    val password: EncodedPassword,
    val passwordUpdatedAt: HelsinkiDateTime,
)

fun Database.Transaction.insert(citizenUser: DevCitizenUser) {
    execute {
        sql(
            """
INSERT INTO citizen_user (id, username, username_updated_at, password, password_updated_at)
VALUES (${bind(citizenUser.id)}, ${bind(citizenUser.username)}, ${bind(citizenUser.usernameUpdatedAt)}, ${bindJson(citizenUser.password)}, ${bind(citizenUser.passwordUpdatedAt)})
""",
        )
    }
}

fun Database.Transaction.insert(row: DevSfiMessageEvent) {
    execute {
        sql(
            """
INSERT INTO sfi_message_event (id, created_at, updated_at, message_id, event_type, event_time)
VALUES (${bind(row.id)}, ${bind(row.createdAt)}, ${bind(row.updatedAt)}, ${bind(row.messageId)}, ${bind(row.eventType)}, ${bind(row.eventTime)})
""",
        )
    }
}

fun Database.Transaction.insert(hq: DevHolidayQuestionnaire) {
    execute {
        sql(
            """
INSERT INTO holiday_period_questionnaire (id, type, absence_type, requires_strong_auth, active, title, description, description_link, condition_continuous_placement, period_options, period_option_label, period, absence_type_threshold)
VALUES (${bind(hq.id)}, ${bind(hq.type)}, ${bind(hq.absenceType)}, ${bind(hq.requiresStrongAuth)}, ${bind(hq.active)}, ${bindJson(hq.title)}, ${bindJson(hq.description)}, ${bindJson(hq.descriptionLink)}, ${bind(hq.conditions.continuousPlacement)}, ${bind(hq.periodOptions)}, ${bindJson(hq.periodOptionLabel)}, ${bind(hq.period)}, ${bind(hq.absenceTypeThreshold)})
""",
        )
    }
}

fun Database.Transaction.insert(hqa: DevHolidayQuestionnaireAnswer) {
    execute {
        sql(
            """
INSERT INTO holiday_questionnaire_answer (id, modified_by, questionnaire_id, child_id, fixed_period, open_ranges)
VALUES (${bind(hqa.id)}, ${bind(hqa.modifiedBy)}, ${bind(hqa.questionnaireId)}, ${bind(hqa.childId)}, ${bind(hqa.fixedPeriod)}, ${bind(hqa.openRanges)} )
""",
        )
    }
}

@IgnorableReturnValue
fun Database.Transaction.insert(row: DevDecisionReasoningGeneric): DecisionGenericReasoningId =
    createUpdate {
        sql(
            """
INSERT INTO decision_reasoning_generic (id, collection_type, valid_from, text_fi, text_sv, ready, created_at, modified_at)
VALUES (${bind(row.id)}, ${bind(row.collectionType)}, ${bind(row.validFrom)}, ${bind(row.textFi)}, ${bind(row.textSv)}, ${bind(row.ready)}, ${bind(row.createdAt)}, ${bind(row.modifiedAt)})
RETURNING id
""",
        )
    }
    .executeAndReturnGeneratedKeys()
    .exactlyOne<DecisionGenericReasoningId>()

val defaultDaycareDecisionReasoningGeneric =
    DevDecisionReasoningGeneric(
        collectionType = DecisionReasoningCollectionType.DAYCARE,
        textFi = "Generic daycare reasoning",
        textSv = "Generic daycare reasoning sv",
        validFrom = LocalDate.of(2000, 1, 1),
        createdAt = HelsinkiDateTime.of(LocalDate.of(2000, 1, 1), LocalTime.of(12, 0, 0)),
        modifiedAt = HelsinkiDateTime.of(LocalDate.of(2000, 1, 1), LocalTime.of(12, 0, 0)),
    )
val defaultPreschoolDecisionReasoningGeneric =
    DevDecisionReasoningGeneric(
        collectionType = DecisionReasoningCollectionType.PRESCHOOL,
        textFi = "Generic preschool reasoning",
        textSv = "Generic preschool reasoning sv",
        validFrom = LocalDate.of(2000, 1, 1),
        createdAt = HelsinkiDateTime.of(LocalDate.of(2000, 1, 1), LocalTime.of(12, 0, 0)),
        modifiedAt = HelsinkiDateTime.of(LocalDate.of(2000, 1, 1), LocalTime.of(12, 0, 0)),
    )
val defaultClubDecisionReasoningGeneric =
    DevDecisionReasoningGeneric(
        collectionType = DecisionReasoningCollectionType.CLUB,
        textFi = "Generic club reasoning",
        textSv = "Generic club reasoning sv",
        validFrom = LocalDate.of(2000, 1, 1),
        createdAt = HelsinkiDateTime.of(LocalDate.of(2000, 1, 1), LocalTime.of(12, 0, 0)),
        modifiedAt = HelsinkiDateTime.of(LocalDate.of(2000, 1, 1), LocalTime.of(12, 0, 0)),
    )

@IgnorableReturnValue
fun Database.Transaction.insertDefaultDecisionGenericReasonings():
    Map<DecisionReasoningCollectionType, DecisionGenericReasoningId> {
    return mapOf(
        DecisionReasoningCollectionType.DAYCARE to insert(defaultDaycareDecisionReasoningGeneric),
        DecisionReasoningCollectionType.PRESCHOOL to
            insert(defaultPreschoolDecisionReasoningGeneric),
        DecisionReasoningCollectionType.CLUB to insert(defaultClubDecisionReasoningGeneric),
    )
}

@IgnorableReturnValue
fun Database.Transaction.insert(
    row: DevDecisionReasoningIndividual,
): DecisionIndividualReasoningId = createUpdate {
    sql(
        """
INSERT INTO decision_reasoning_individual (id, collection_type, language, title, text, removed_at, created_at, modified_at)
VALUES (${bind(row.id)}, ${bind(row.collectionType)}, ${bind(row.language)}, ${bind(row.title)}, ${bind(row.text)}, ${bind(row.removedAt)}, ${bind(row.createdAt)}, ${bind(row.modifiedAt)})
RETURNING id
""",
    )
}
    .executeAndReturnGeneratedKeys()
    .exactlyOne<DecisionIndividualReasoningId>()

data class DevKoskiUploadError(
    val childId: ChildId,
    val unitId: DaycareId,
    val type: KoskiStudyRightType = KoskiStudyRightType.PRESCHOOL,
    val error: String = "{}",
    val statusCode: Int = 400,
    val erroredAt: HelsinkiDateTime = HelsinkiDateTime.now(),
    val erroredSince: HelsinkiDateTime = HelsinkiDateTime.now(),
)

fun Database.Transaction.insert(row: DevKoskiUploadError) = createUpdate {
    sql(
        """
INSERT INTO koski_upload_error (child_id, unit_id, type, error, status_code, errored_at, errored_since)
VALUES (${bind(row.childId)}, ${bind(row.unitId)}, ${bind(row.type)}::koski_study_right_type, ${bind(row.error)}, ${bind(row.statusCode)}, ${bind(row.erroredAt)}, ${bind(row.erroredSince)})
""",
    )
}
    .execute()
