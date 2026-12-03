// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useCallback, useMemo, useState } from 'react'
import styled from 'styled-components'

import { combine, isLoading } from 'lib-common/api'
import type FiniteDateRange from 'lib-common/finite-date-range'
import type { DaycareGroup } from 'lib-common/generated/api-types/daycare'
import type { Child } from 'lib-common/generated/api-types/reservations'
import type { DaycareId } from 'lib-common/generated/api-types/shared'
import type LocalDate from 'lib-common/local-date'
import { useQueryResult } from 'lib-common/query'
import { colors } from 'lib-common/themes/evaka-theme'
import type { UUID } from 'lib-common/types'
import { IconOnlyButton } from 'lib-components/atoms/buttons/IconOnlyButton'
import {
  FixedSpaceColumn,
  FixedSpaceRow
} from 'lib-components/layout/flex-helpers'
import LabelValueList from 'lib-components/molecules/LabelValueList'
import { fontWeights, Label } from 'lib-components/typography'
import { featureFlags } from 'lib-customizations/employee'
import { faChevronDown, faChevronUp } from 'lib-icons'

import { useTranslation } from '../../../state/i18n'
import { AbsenceLegend } from '../../absences/AbsenceLegend'
import { renderResult } from '../../async-rendering'
import type { AttendanceGroupFilter } from '../TabCalendar'
import {
  realtimeStaffAttendancesQuery,
  unitAttendanceReservationsQuery
} from '../queries'

import type { ChildDateEditorTarget } from './ChildDateModal'
import ChildDateModal from './ChildDateModal'
import ChildReservationsTable from './ChildReservationsTable'
import ReservationModalSingleChild from './ReservationModalSingleChild'
import StaffAttendanceTable from './StaffAttendanceTable'

const Time = styled.span`
  font-weight: ${fontWeights.normal};
  display: inline-block;
  // match absence legend row height
  min-height: 22px;
  padding: 1px 4px;
`

const AttendanceTime = styled(Time)`
  font-weight: ${fontWeights.semibold};
  background: ${colors.grayscale.g4};
`

const Footnote = styled.div`
  color: ${colors.grayscale.g70};
  font-size: 14px;
  margin-top: -24px;
`

interface Props {
  unitId: DaycareId
  selectedGroup: AttendanceGroupFilter
  selectedDate: LocalDate
  setSelectedDate: (date: LocalDate) => void
  realtimeStaffAttendanceEnabled: boolean
  normalOperationDays: number[]
  shiftCareOperationDays: number[] | undefined
  groups: DaycareGroup[]
  weekRange: FiniteDateRange
}

export default React.memo(function UnitAttendanceReservationsView({
  unitId,
  selectedGroup,
  selectedDate,
  realtimeStaffAttendanceEnabled,
  normalOperationDays,
  shiftCareOperationDays,
  groups,
  weekRange
}: Props) {
  const { i18n } = useTranslation()

  const childReservations = useQueryResult(
    unitAttendanceReservationsQuery({
      unitId,
      from: weekRange.start,
      to: weekRange.end,
      includeNonOperationalDays: featureFlags.intermittentShiftCare ?? false
    })
  )

  const staffAttendances = useQueryResult(
    realtimeStaffAttendancesQuery({
      unitId,
      start: weekRange.start,
      end: weekRange.end
    })
  )

  const [creatingReservationChild, setCreatingReservationChild] =
    useState<Child>()

  const [childDateEditorTarget, setChildDateEditorTarget] =
    useState<ChildDateEditorTarget | null>(null)

  const legendTimeLabels = useMemo(() => {
    const t = i18n.unit.attendanceReservations.legend
    const indicator = i18n.unit.attendanceReservations.serviceTimeIndicator
    return Object.entries({
      [t.reservation]: <Time>{t.hhmm}</Time>,
      [t.serviceTime]: (
        <Time>
          {t.hhmm} {indicator}
        </Time>
      ),
      [t.attendanceTime]: <AttendanceTime>{t.hhmm}</AttendanceTime>
    }).map(([value, label]) => ({ label, value }))
  }, [i18n])

  const groupFilter = useCallback(
    (ids: UUID[]) =>
      selectedGroup.type === 'group' && ids.includes(selectedGroup.id),
    [selectedGroup]
  )

  const combinedData = combine(childReservations, staffAttendances)

  const [legendVisible, setLegendVisible] = useState(false)

  return renderResult(combinedData, ([childData, staffData]) => (
    <>
      {creatingReservationChild && (
        <ReservationModalSingleChild
          child={creatingReservationChild}
          notYetReservableHolidayPeriods={
            childData.notYetReservableHolidayPeriods[
              creatingReservationChild.id
            ] ?? []
          }
          onClose={() => setCreatingReservationChild(undefined)}
          unitId={unitId}
          normalOperationDays={normalOperationDays}
          shiftCareOperationDays={shiftCareOperationDays}
        />
      )}
      {childDateEditorTarget && (
        <ChildDateModal
          target={childDateEditorTarget}
          notYetReservableHolidayPeriods={
            childData.notYetReservableHolidayPeriods[
              childDateEditorTarget.child.id
            ] ?? []
          }
          unitId={unitId}
          onClose={() => setChildDateEditorTarget(null)}
        />
      )}

      <FixedSpaceColumn
        $spacing="L"
        data-qa="staff-attendances-status"
        data-isloading={isLoading(combinedData)}
      >
        {selectedGroup.type === 'staff' ? (
          <StaffAttendanceTable
            unitId={unitId}
            operationalDays={childData.days}
            staffAttendances={staffData.staff}
            externalAttendances={staffData.extraAttendances}
            groups={groups}
            groupFilter={null}
            defaultGroup={null}
          />
        ) : (
          <>
            <ChildReservationsTable
              unitId={unitId}
              days={childData.days}
              childBasics={childData.children}
              onMakeReservationForChild={setCreatingReservationChild}
              onOpenEditForChildDate={(childId, date) => {
                const child = childData.children.find((c) => c.id === childId)
                const day = childData.days.find((d) => d.date === date)
                const childDayRecord = day?.children?.find(
                  (c) => c.childId === childId
                )
                if (child && day && childDayRecord) {
                  setChildDateEditorTarget({
                    date,
                    dateInfo: day.dateInfo,
                    child,
                    childDayRecord
                  })
                }
              }}
              selectedDate={selectedDate}
              selectedGroup={selectedGroup}
            />
            <Footnote data-qa="created-by-employee-footnote">
              {i18n.unit.attendanceReservations.createdByEmployee}
            </Footnote>
            <div>
              <FixedSpaceRow $alignItems="center">
                <Label id="legend-title-label">
                  {i18n.absences.legendTitle}
                </Label>
                <IconOnlyButton
                  icon={legendVisible ? faChevronUp : faChevronDown}
                  onClick={() => setLegendVisible(!legendVisible)}
                  aria-labelledby="legend-title-label"
                />
              </FixedSpaceRow>
              {legendVisible && (
                <FixedSpaceColumn $alignItems="flex-start" $spacing="XL">
                  <LabelValueList
                    spacing="small"
                    horizontalSpacing="small"
                    labelWidth="fit-content(40%)"
                    contents={legendTimeLabels}
                  />
                  <FixedSpaceColumn $spacing="xs">
                    <AbsenceLegend icons showAdditionalLegendItems />
                  </FixedSpaceColumn>
                </FixedSpaceColumn>
              )}
            </div>
            {realtimeStaffAttendanceEnabled &&
            selectedGroup.type === 'group' ? (
              <StaffAttendanceTable
                unitId={unitId}
                operationalDays={childData.days}
                staffAttendances={staffData.staff}
                externalAttendances={staffData.extraAttendances}
                groups={groups}
                groupFilter={groupFilter}
                defaultGroup={selectedGroup.id}
              />
            ) : null}
          </>
        )}
      </FixedSpaceColumn>
    </>
  ))
})
