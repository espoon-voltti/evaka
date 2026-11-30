// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { DaycareId } from 'lib-common/generated/api-types/shared'
import { Queries } from 'lib-common/query'

import {
  futureAbsencesOfChild,
  notYetReservableHolidayPeriodsOfChild
} from '../generated/api-clients/absence'
import {
  cancelFullDayAbsence,
  deleteAbsenceRange,
  getAttendanceStatuses,
  getExpectedAbsencesOnDepartures,
  postAbsenceRange,
  postArrivals,
  postDepartures,
  postFullDayAbsence,
  returnToComing,
  returnToPresent
} from '../generated/api-clients/attendance'
import { deleteImage, putImage } from '../generated/api-clients/childimages'
import {
  getChildReservationsForDay,
  getConfirmedRangeData,
  getReservationStatisticsForConfirmedDays,
  setConfirmedRangeReservations
} from '../generated/api-clients/reservations'
import { getBasicInfo } from '../generated/api-clients/sensitive'

import { getUnitChildren } from './api'

const q = new Queries()

export const childrenQuery = q.query(getUnitChildren, {
  staleTime: 5 * 60 * 1000
})

export const childBasicInfoQuery = q.query(getBasicInfo, {
  staleTime: 5 * 60 * 1000
})

export const attendanceStatusesQuery = q.query(getAttendanceStatuses, {
  staleTime: 5 * 60 * 1000
})

export const expectedAbsencesOnDeparturesQuery = q.query(
  getExpectedAbsencesOnDepartures
)

export const confirmedDayReservationsQuery = q.query(getChildReservationsForDay)

export const confirmedDaysReservationsStatisticsQuery = q.query(
  getReservationStatisticsForConfirmedDays
)

export const getConfirmedRangeQuery = q.query(getConfirmedRangeData)

export const getFutureAbsencesByChildQuery = q.query(futureAbsencesOfChild)

export const notYetReservableHolidayPeriodsOfChildQuery = q.query(
  notYetReservableHolidayPeriodsOfChild
)

export const setConfirmedRangeMutation = q.mutation(
  setConfirmedRangeReservations,
  [
    ({ childId }) => getConfirmedRangeQuery({ childId }),
    ({ childId }) => getFutureAbsencesByChildQuery({ childId })
  ]
)

export const createFullDayAbsenceMutation = q.mutation(postFullDayAbsence, [
  ({ unitId }) => attendanceStatusesQuery({ unitId })
])

export const createArrivalMutation = q.mutation(postArrivals, [
  ({ unitId }) => attendanceStatusesQuery({ unitId })
])

export const createDeparturesMutation = q.mutation(postDepartures, [
  ({ unitId }) => attendanceStatusesQuery({ unitId })
])

export const returnToPresentMutation = q.mutation(returnToPresent, [
  ({ unitId }) => attendanceStatusesQuery({ unitId })
])

export const returnToComingMutation = q.mutation(returnToComing, [
  ({ unitId }) => attendanceStatusesQuery({ unitId })
])

export const cancelAbsenceMutation = q.mutation(cancelFullDayAbsence, [
  ({ unitId }) => attendanceStatusesQuery({ unitId })
])

export const uploadChildImageMutation = q.parametricMutation<{
  unitId: DaycareId
}>()(putImage, [({ unitId }) => childrenQuery(unitId)])

export const deleteChildImageMutation = q.parametricMutation<{
  unitId: DaycareId
}>()(deleteImage, [({ unitId }) => childrenQuery(unitId)])

export const postAbsenceRangeMutation = q.mutation(postAbsenceRange, [
  ({ childId }) => getFutureAbsencesByChildQuery({ childId })
])

export const deleteAbsenceRangeMutation = q.mutation(deleteAbsenceRange, [
  ({ childId }) => getFutureAbsencesByChildQuery({ childId })
])
