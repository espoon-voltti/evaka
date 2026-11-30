// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { FontAwesomeIcon } from '@fortawesome/react-fontawesome'
import React, { useMemo } from 'react'
import styled, { css } from 'styled-components'
import { Link } from 'wouter'

import type {
  AttendanceChild,
  AttendanceStatus
} from 'lib-common/generated/api-types/attendance'
import LocalDate from 'lib-common/local-date'
import { constantQuery, useQuery, useQueryResult } from 'lib-common/query'
import { attendanceColors, colors } from 'lib-common/themes/evaka-theme'
import RoundIcon from 'lib-components/atoms/RoundIcon'
import { FixedSpaceRow } from 'lib-components/layout/flex-helpers'
import { PersonName } from 'lib-components/molecules/PersonNames'
import { Bold, InformationText } from 'lib-components/typography'
import { defaultMargins } from 'lib-components/white-space'
import { fasExclamation } from 'lib-icons'
import { farStickyNote, farUser, farUsers } from 'lib-icons'
import { faCheck } from 'lib-icons'

import { routes } from '../App'
import { groupNotesQuery } from '../child-notes/queries'
import { getTodaysServiceTimes } from '../common/dailyServiceTimes'
import { useTranslation } from '../common/i18n'
import { isUnitView } from '../common/unit-or-group'
import type { UnitOrGroup } from '../common/unit-or-group'
import { unitInfoQuery } from '../units/queries'

import type { ListItem } from './ChildList'
import { Reservations } from './Reservations'

const imageHeight = '56px'

const ChildBox = styled.div`
  align-items: center;
  display: flex;
  padding: ${defaultMargins.xs} ${defaultMargins.s};
  border-radius: 2px;
  background-color: ${colors.grayscale.g0};
`

const contentBox = css`
  display: flex;
  flex-direction: row;
  align-items: center;
  justify-content: space-between;
  width: 100%;
`

const AttendanceLinkBox = styled(Link)`
  ${contentBox}
`

const MultiselectBox = styled.div`
  ${contentBox}
`

export const IconBox = styled.div<{ $type: AttendanceStatus }>`
  background-color: ${(props) => attendanceColors[props.$type]};
  border-radius: 50%;
  box-shadow: 0 0 0 2px ${(props) => attendanceColors[props.$type]};
  border: 2px solid ${colors.grayscale.g0};
`

const MainInfoColumn = styled.div`
  margin-left: 24px;
  flex-grow: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
  min-height: ${imageHeight};
`

const RightColumn = styled.div`
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  align-items: flex-end;
  min-height: ${imageHeight};
  margin-left: ${defaultMargins.xs};
`

const NameRow = styled.div`
  display: flex;
  justify-content: space-between;
  width: 100%;
  word-break: break-word;
`

const DetailsText = styled.div`
  color: ${colors.grayscale.g70};
  font-size: 0.875em;
`

const RoundImage = styled.img`
  border-radius: 9000px;
  width: ${imageHeight};
  height: ${imageHeight};
  display: block;
`

const GroupName = styled(InformationText)`
  text-align: right;
  font-size: 12px;
`

const RoundIconOnTop = styled(RoundIcon)`
  position: absolute;
  left: 40px;
  top: -20px;
  z-index: 2;
  & span {
    font-size: 12px;
  }
`

const IconPlacementBox = styled.div`
  position: relative;
  width: 0;
  height: 0;
`

const CheckCircleOff = styled.div`
  height: 40px;
  width: 40px;
  border-radius: 100%;
  border: 1px solid ${(p) => p.theme.colors.main.m1};
`

const CheckCircleOn = styled(CheckCircleOff)`
  background-color: ${(p) => p.theme.colors.main.m1};
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
  line-height: 24px;
`

interface ChildListItemProps {
  unitOrGroup: UnitOrGroup
  child: ListItem
  type?: AttendanceStatus
  childAttendanceUrl: string
  selected: boolean | null // null = not in multiselect mode
  onChangeSelected: (selected: boolean) => void
}

export default React.memo(function ChildListItem({
  unitOrGroup,
  child,
  type,
  selected,
  onChangeSelected,
  childAttendanceUrl
}: ChildListItemProps) {
  const { i18n } = useTranslation()
  const unitId = unitOrGroup.unitId
  const unitInfoResponse = useQueryResult(unitInfoQuery({ unitId }))

  const { data: groupNotes = [] } = useQuery(
    child.groupId
      ? groupNotesQuery({ groupId: child.groupId })
      : constantQuery([])
  )
  const groupName = unitInfoResponse
    .map(
      ({ groups }) =>
        groups.find((elem) => elem.id === child.groupId)?.name.toUpperCase() ??
        ''
    )
    .getOrElse('')

  const infoText: React.ReactNode = !type ? (
    groupName
  ) : (
    <ChildReservationInfo child={child} />
  )

  const maybeGroupName = type && isUnitView(unitOrGroup) ? groupName : undefined

  const hasActiveStickyNote = child.stickyNotes.some((n) =>
    n.expires.isEqualOrAfter(LocalDate.todayInSystemTz())
  )

  return (
    <ChildBox data-qa={`child-${child.id}`}>
      {selected === null ? (
        <AttendanceLinkBox to={childAttendanceUrl}>
          <ChildMainInfo
            child={child}
            type={type}
            details={
              <FixedSpaceRow $spacing="xs">
                <DetailsText>{infoText}</DetailsText>
                {child.backup && (
                  <RoundIcon content="V" size="m" color={colors.main.m1} />
                )}
              </FixedSpaceRow>
            }
          />
          <RightColumn>
            <GroupName data-qa={`child-group-name-${child.id}`}>
              {maybeGroupName}
            </GroupName>
            <FixedSpaceRow $alignItems="center">
              {hasActiveStickyNote && (
                <Link
                  to={routes.childNotes(unitId, child.id).value}
                  data-qa="link-child-daycare-daily-note"
                >
                  <RoundIcon
                    content={fasExclamation}
                    color={colors.accents.a5orangeLight}
                    size="m"
                  />
                </Link>
              )}
              {child.dailyNote && (
                <Link
                  to={routes.childNotes(unitId, child.id).value}
                  data-qa="link-child-daycare-daily-note"
                >
                  <RoundIcon
                    content={farStickyNote}
                    color={colors.accents.a9pink}
                    size="m"
                  />
                </Link>
              )}
              {child.groupId && groupNotes.length > 0 && (
                <Link
                  to={routes.childNotes(unitId, child.id).value}
                  data-qa="link-child-daycare-daily-note"
                >
                  <RoundIcon
                    content={farUsers}
                    color={colors.main.m4}
                    size="m"
                  />
                </Link>
              )}
            </FixedSpaceRow>
          </RightColumn>
        </AttendanceLinkBox>
      ) : (
        <MultiselectBox onClick={() => onChangeSelected(!selected)}>
          <ChildMainInfo
            child={child}
            type={type}
            details={
              <DetailsText>
                {selected
                  ? i18n.attendances.actions.multiselect.selected
                  : i18n.attendances.actions.multiselect.select}
              </DetailsText>
            }
          />
          <RightColumn>
            {selected ? (
              <CheckCircleOn>
                <FontAwesomeIcon icon={faCheck} color={colors.grayscale.g0} />
              </CheckCircleOn>
            ) : (
              <CheckCircleOff />
            )}
          </RightColumn>
        </MultiselectBox>
      )}
    </ChildBox>
  )
})

const ChildMainInfo = React.memo(function ChildMainInfo({
  child,
  type,
  details
}: {
  child: ListItem
  type?: AttendanceStatus
  details: React.ReactNode
}) {
  return (
    <>
      <ChildImage child={child} type={type} />
      <MainInfoColumn>
        <NameRow>
          <Bold data-qa="child-name">
            <PersonName person={child} format="First Last (Preferred)" />
          </Bold>
        </NameRow>
        {details}
      </MainInfoColumn>
    </>
  )
})

export const ChildImage = React.memo(function ChildImage({
  child,
  type
}: {
  child: AttendanceChild
  type?: AttendanceStatus
}) {
  const childAge = LocalDate.todayInHelsinkiTz().differenceInYears(
    child.dateOfBirth
  )
  return (
    <IconBox $type={type ?? 'COMING'}>
      {child.imageUrl ? (
        <RoundImage src={child.imageUrl} />
      ) : (
        <RoundIcon
          content={farUser}
          color={type ? attendanceColors[type] : colors.main.m1}
          size="XL"
        />
      )}
      <IconPlacementBox>
        <RoundIconOnTop
          content={`${childAge}v`}
          color={childAge < 3 ? colors.accents.a6turquoise : colors.main.m1}
          size="m"
        />
      </IconPlacementBox>
    </IconBox>
  )
})

function ChildReservationInfo(props: { child: AttendanceChild }) {
  const { reservations, dailyServiceTimes, scheduleType } = props.child
  const { i18n } = useTranslation()

  const reservationsWithTimes = useMemo(
    () =>
      reservations.flatMap((reservation) =>
        reservation.type === 'TIMES' ? [reservation] : []
      ),
    [reservations]
  )
  if (reservationsWithTimes.length > 0) {
    return <Reservations reservations={reservationsWithTimes} />
  }
  if (scheduleType === 'FIXED_SCHEDULE') {
    return <em>{i18n.attendances.serviceTime.present}</em>
  }

  const todaysServiceTime = getTodaysServiceTimes(dailyServiceTimes)

  return (
    <em>
      {typeof todaysServiceTime !== 'string'
        ? i18n.attendances.serviceTime.serviceTodayShort(
            todaysServiceTime.formatStart(),
            todaysServiceTime.formatEnd()
          )
        : reservations.length > 0
          ? i18n.attendances.serviceTime.reservationNoTimes
          : todaysServiceTime === 'not_set'
            ? i18n.attendances.serviceTime.notSetShort
            : todaysServiceTime === 'not_today'
              ? i18n.attendances.serviceTime.noServiceTodayShort
              : i18n.attendances.serviceTime.variableTimesShort}
    </em>
  )
}
