// SPDX-FileCopyrightText: 2017-2021 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

package evaka.core.absence

import evaka.core.Audit
import evaka.core.AuditContext
import evaka.core.CitizenCalendarEnv
import evaka.core.holidayperiod.getNotYetReservableHolidayPeriods
import evaka.core.holidayperiod.isNotYetReservable
import evaka.core.reservations.clearOldReservations
import evaka.core.reservations.deleteReservationsFromHolidayPeriodDates
import evaka.core.reservations.getReservableRange
import evaka.core.shared.ChildId
import evaka.core.shared.FeatureConfig
import evaka.core.shared.GroupId
import evaka.core.shared.auth.AuthenticatedUser
import evaka.core.shared.db.Database
import evaka.core.shared.domain.EvakaClock
import evaka.core.shared.security.AccessControl
import evaka.core.shared.security.Action
import java.time.LocalDate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/employee/absences")
class AbsenceController(
    private val accessControl: AccessControl,
    private val featureConfig: FeatureConfig,
    private val citizenCalendarEnv: CitizenCalendarEnv,
) {
    @GetMapping("/{groupId}")
    fun groupMonthCalendar(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestParam year: Int,
        @RequestParam month: Int,
        @PathVariable groupId: GroupId,
    ): GroupMonthCalendar {
        val audit = AuditContext().add(groupId).observeDate(LocalDate.of(year, month, 1))
        return db.connect { dbc ->
                dbc.read {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Group.READ_ABSENCES,
                        groupId,
                    )
                    getGroupMonthCalendar(
                            it,
                            clock.today(),
                            groupId,
                            year,
                            month,
                            featureConfig,
                            citizenCalendarEnv.calendarOpenBeforePlacementDays,
                        )
                        .also { calendar -> audit.add(calendar.children.map { child -> child.id }) }
                }
            }
            .also { audit.log(Audit.AbsenceRead, clock) }
    }

    @PostMapping("/{groupId}")
    fun upsertAbsences(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @RequestBody absences: List<AbsenceUpsert>,
        @PathVariable groupId: GroupId,
    ) {
        val children = absences.map { it.childId }.distinct()
        val audit =
            AuditContext().add(groupId).add(children).observeDate(absences.minOfOrNull { it.date })

        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Group.CREATE_ABSENCES,
                        groupId,
                    )
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.CREATE_ABSENCE,
                        children,
                    )

                    // Delete reservations in the unconfirmed range that are now covered by
                    // absences.
                    //
                    // This is not entirely accurate: If the child's service need has billable and
                    // non-billable parts (e.g. PRESCHOOL_DAYCARE) and only billable or non-billable
                    // absence is added, then the reservation's time should be adjusted instead of
                    // just deleting the reservation.
                    //
                    // Example:
                    // - Add reservation 8-16
                    // - Add absence for the billable category
                    // - Reservation should adjusted to be 9-13 (or whatever the unit's preschool
                    //   hours are)
                    //
                    // Just deleting the reservations is good enough for now, let's fix it later if
                    // needed.
                    //
                    val reservableRange =
                        getReservableRange(
                            clock.now(),
                            featureConfig.citizenReservationThresholdHours,
                        )
                    val notYetReservableHolidayPeriods =
                        tx.getNotYetReservableHolidayPeriods(
                            clock.today(),
                            children.toSet(),
                            citizenCalendarEnv.calendarOpenBeforePlacementDays,
                        )
                    val savedAbsences = absences.filter {
                        !notYetReservableHolidayPeriods.isNotYetReservable(it.childId, it.date)
                    }
                    tx.clearOldReservations(
                            savedAbsences
                                .filter { reservableRange.includes(it.date) }
                                .map { it.childId to it.date },
                        )
                        .also { audit.add(it) }

                    tx.upsertAbsences(clock.now(), user.evakaUserId, savedAbsences).also {
                        audit.add(it)
                    }
                }
            }
            .also { audit.log(Audit.AbsenceUpsert, clock) }
    }

    @PostMapping("/{groupId}/present")
    fun addPresences(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable groupId: GroupId,
        @RequestBody deletions: List<Presence>,
    ) {
        val children = deletions.map { it.childId }.distinct()
        val audit =
            AuditContext().add(groupId).add(children).observeDate(deletions.minOfOrNull { it.date })
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Group.DELETE_ABSENCES,
                        groupId,
                    )
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.DELETE_ABSENCE,
                        children,
                    )
                    tx.batchDeleteAbsences(deletions).also { audit.add(it) }
                    val notYetReservableHolidayPeriods =
                        tx.getNotYetReservableHolidayPeriods(
                            clock.today(),
                            children.toSet(),
                            citizenCalendarEnv.calendarOpenBeforePlacementDays,
                        )
                    tx.addMissingHolidayReservations(
                            user.evakaUserId,
                            deletions
                                .filter {
                                    !notYetReservableHolidayPeriods.isNotYetReservable(
                                        it.childId,
                                        it.date,
                                    )
                                }
                                .map { HolidayReservationCreate(it.childId, it.date) },
                        )
                        .also { audit.add(it) }
                }
            }
            .also { audit.log(Audit.AbsenceDelete, clock) }
    }

    data class HolidayReservationsDelete(val childId: ChildId, val date: LocalDate)

    @PostMapping("/{groupId}/delete-holiday-reservations")
    fun deleteHolidayReservations(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable groupId: GroupId,
        @RequestBody body: List<HolidayReservationsDelete>,
    ) {
        if (body.isEmpty()) return

        val children = body.map { it.childId }.distinct()
        val audit = AuditContext().add(groupId).add(children).observeDate(body.minOf { it.date })
        db.connect { dbc ->
                dbc.transaction { tx ->
                    accessControl.requirePermissionFor(
                        tx,
                        user,
                        clock,
                        Action.Child.DELETE_HOLIDAY_RESERVATIONS,
                        children,
                    )
                    val pairs = body.map { Pair(it.childId, it.date) }
                    tx.deleteReservationsFromHolidayPeriodDates(pairs).also { audit.add(it) }
                    tx.deleteAbsencesFromHolidayPeriodDates(pairs).also { audit.add(it) }
                }
            }
            .also { audit.log(Audit.AttendanceReservationDelete, clock) }
    }

    @GetMapping("/by-child/{childId}")
    fun getAbsencesOfChild(
        db: Database,
        user: AuthenticatedUser.Employee,
        clock: EvakaClock,
        @PathVariable childId: ChildId,
        @RequestParam year: Int,
        @RequestParam month: Int,
    ): List<Absence> {
        val audit = AuditContext().add(childId).observeDate(LocalDate.of(year, month, 1))
        return db.connect { dbc ->
                dbc.read {
                    accessControl.requirePermissionFor(
                        it,
                        user,
                        clock,
                        Action.Child.READ_ABSENCES,
                        childId,
                    )
                    getAbsencesOfChildByMonth(it, childId, year, month)
                }
            }
            .also { audit.log(Audit.AbsenceRead, clock) }
    }
}
