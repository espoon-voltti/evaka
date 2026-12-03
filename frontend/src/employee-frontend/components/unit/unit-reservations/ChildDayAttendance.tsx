// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import React, { useCallback, useMemo } from 'react'
import styled from 'styled-components'

import {
  getTimesOnWeekday,
  isIrregular,
  isRegular,
  isVariableTime
} from 'lib-common/api-types/daily-service-times'
import type { ChildServiceNeedInfo } from 'lib-common/generated/api-types/absence'
import type { DailyServiceTimesValue } from 'lib-common/generated/api-types/dailyservicetimes'
import type { ScheduleType } from 'lib-common/generated/api-types/placement'
import type {
  AttendanceTimesForDate,
  Reservation,
  UnitDateInfo
} from 'lib-common/generated/api-types/reservations'
import type LocalDate from 'lib-common/local-date'
import type LocalTime from 'lib-common/local-time'
import { reservationHasTimes } from 'lib-common/reservations'
import { colors } from 'lib-common/themes/evaka-theme'
import type TimeRange from 'lib-common/time-range'
import type TimeRangeEndpoint from 'lib-common/time-range-endpoint'
import Tooltip from 'lib-components/atoms/Tooltip'
import { IconOnlyButton } from 'lib-components/atoms/buttons/IconOnlyButton'
import { fontWeights } from 'lib-components/typography'
import { faCircleEllipsis } from 'lib-icons'
import { faExclamationTriangle } from 'lib-icons'

import { useTranslation } from '../../../state/i18n'

import { DateCell, DetailsToggle, TimeCell, TimesRow } from './ChildDayCommons'
import {
  arrivedMetadata,
  departedMetadata,
  hasMarkingMetadata,
  isChildMarkingRetroactive,
  isOvernightBoundary,
  MarkingTooltipContent
} from './attendance-marking'

interface Props {
  date: LocalDate
  attendanceIndex: number
  dateInfo: UnitDateInfo
  attendance: AttendanceTimesForDate | undefined
  reservations: Reservation[]
  dailyServiceTimes: DailyServiceTimesValue | null
  inOtherUnit: boolean
  isInBackupGroup: boolean
  scheduleType: ScheduleType
  serviceNeedInfo: ChildServiceNeedInfo | undefined
  onStartEdit: () => void
}

export default React.memo(function ChildDayAttendance({
  date,
  attendanceIndex,
  dateInfo,
  attendance,
  reservations,
  dailyServiceTimes,
  inOtherUnit,
  isInBackupGroup,
  scheduleType,
  serviceNeedInfo,
  onStartEdit
}: Props) {
  const { i18n } = useTranslation()

  const expectedTimes = useMemo(() => {
    const serviceTimeRange =
      dailyServiceTimes === null || isVariableTime(dailyServiceTimes)
        ? null
        : isRegular(dailyServiceTimes)
          ? dailyServiceTimes.regularTimes
          : isIrregular(dailyServiceTimes)
            ? getTimesOnWeekday(dailyServiceTimes, date.getIsoDayOfWeek())
            : null

    return getExpectedAttendanceTimes(reservations, serviceTimeRange)
  }, [dailyServiceTimes, reservations, date])

  const isWithinExpectedTimes = useCallback(
    (time: TimeRangeEndpoint) =>
      expectedTimes.some((expected) => expected.includes(time)),
    [expectedTimes]
  )

  const intermittent = serviceNeedInfo?.shiftCare === 'INTERMITTENT'
  const hasShiftCare = intermittent || serviceNeedInfo?.shiftCare === 'FULL'

  const actualOperationTimes = hasShiftCare
    ? dateInfo.isHoliday && !dateInfo.shiftCareOpenOnHoliday
      ? null
      : (dateInfo.shiftCareOperatingTimes ?? dateInfo.normalOperatingTimes)
    : dateInfo.isHoliday
      ? null
      : dateInfo.normalOperatingTimes

  if (actualOperationTimes === null && !intermittent && !attendance) return null

  const unitIsNotOpenOnReservation = reservations.some(
    (reservation) =>
      actualOperationTimes === null ||
      (reservation.type === 'TIMES' &&
        !actualOperationTimes.contains(reservation.range))
  )

  const requiresBackupCare =
    attendanceIndex === 0 &&
    attendance === undefined &&
    intermittent &&
    unitIsNotOpenOnReservation &&
    !inOtherUnit

  const endpointMarking = (
    attendance: AttendanceTimesForDate,
    endpoint: 'arrival' | 'departure',
    time: LocalTime
  ) => {
    const metadata =
      endpoint === 'arrival'
        ? arrivedMetadata(attendance)
        : departedMetadata(attendance)
    const lateAfter =
      endpoint === 'arrival' ? attendance.endDate : attendance.date
    return {
      tooltip: hasMarkingMetadata(metadata) ? (
        <MarkingTooltipContent
          metadata={metadata}
          date={isOvernightBoundary(time, endpoint) ? null : lateAfter}
        />
      ) : (
        i18n.unit.attendanceReservations.lastModified(
          attendance.modifiedAt.format(),
          attendance.modifiedBy.name
        )
      ),
      retroactive: isChildMarkingRetroactive(
        metadata,
        time,
        endpoint,
        lateAfter
      )
    }
  }

  const arrival = attendance
    ? endpointMarking(
        attendance,
        'arrival',
        attendance.interval.start.asLocalTime()
      )
    : null
  const departure = attendance?.interval.end
    ? endpointMarking(
        attendance,
        'departure',
        attendance.interval.end.asLocalTime()
      )
    : null

  return (
    <AttendanceDateCell>
      {!inOtherUnit && !isInBackupGroup ? (
        <TimesRow data-qa={`attendance-${date.formatIso()}-${attendanceIndex}`}>
          {requiresBackupCare ? (
            <TimeCell data-qa="backup-care-required-warning" $warning>
              {i18n.unit.attendanceReservations.requiresBackupCare}{' '}
              <FontAwesomeIcon
                icon={faExclamationTriangle}
                color={colors.status.warning}
              />
            </TimeCell>
          ) : (
            <>
              <AttendanceTime
                data-qa="attendance-start"
                $warning={
                  attendance
                    ? !isWithinExpectedTimes(attendance.interval.start)
                    : false
                }
              >
                {attendance && arrival ? (
                  <Tooltip
                    tooltip={arrival.tooltip}
                    data-qa="attendance-start-tooltip"
                  >
                    {attendance.interval.formatStart()}
                    {arrival.retroactive && '*'}
                  </Tooltip>
                ) : (
                  '-'
                )}
              </AttendanceTime>
              <AttendanceTime
                data-qa="attendance-end"
                $warning={
                  attendance?.interval?.end
                    ? !isWithinExpectedTimes(attendance.interval.end)
                    : false
                }
              >
                {attendance && departure ? (
                  <Tooltip
                    tooltip={departure.tooltip}
                    data-qa="attendance-end-tooltip"
                  >
                    {attendance.interval.formatEnd()}
                    {departure.retroactive && '*'}
                  </Tooltip>
                ) : (
                  '-'
                )}
              </AttendanceTime>
            </>
          )}
        </TimesRow>
      ) : null}
      {!inOtherUnit && !isInBackupGroup && scheduleType !== 'TERM_BREAK' && (
        <DetailsToggle>
          <IconOnlyButton
            icon={faCircleEllipsis}
            onClick={onStartEdit}
            data-qa="open-details"
            aria-label={i18n.common.open}
          />
        </DetailsToggle>
      )}
    </AttendanceDateCell>
  )
})

const getExpectedAttendanceTimes = (
  reservations: Reservation[],
  serviceTimeOfDay: TimeRange | null
): TimeRange[] => {
  const reservationTimes = reservations
    .filter(reservationHasTimes)
    .map((r) => r.range)

  if (reservationTimes.length > 0) return reservationTimes

  if (serviceTimeOfDay) return [serviceTimeOfDay]

  return []
}

export const AttendanceDateCell = styled(DateCell)`
  background-color: ${colors.grayscale.g4};
  position: relative;
  height: 38px;
  padding-right: 12px;

  &:hover {
    ${DetailsToggle} {
      visibility: visible;
    }
  }
`

const AttendanceTime = styled(TimeCell)`
  font-weight: ${fontWeights.semibold};
`
