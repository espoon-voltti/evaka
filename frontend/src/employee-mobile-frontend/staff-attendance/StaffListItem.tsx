// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'
import styled, { useTheme } from 'styled-components'
import { Link } from 'wouter'

import { colors } from 'lib-common/themes/evaka-theme'
import RoundIcon from 'lib-components/atoms/RoundIcon'
import { Bold } from 'lib-components/typography'
import { defaultMargins } from 'lib-components/white-space'
import { farUser } from 'lib-icons'

import { routes } from '../App'
import type { UnitOrGroup } from '../common/unit-or-group'

import type { Staff } from './utils'

const StaffBox = styled.div`
  display: flex;
  flex-direction: row;
  background-color: ${colors.grayscale.g0};
  padding: ${defaultMargins.xs} ${defaultMargins.s};
  border-bottom: 1px solid ${colors.grayscale.g15};
`

const AttendanceLinkBox = styled(Link)`
  align-items: center;
  display: flex;
  width: 100%;
`

const imageHeight = '56px'

const StaffBoxInfo = styled.div`
  margin-left: 24px;
  flex-grow: 1;
  display: flex;
  flex-direction: row;
  align-items: center;
  gap: ${defaultMargins.xs};
  min-height: ${imageHeight};
  color: ${colors.grayscale.g100};
  overflow: hidden;
`

const StaffName = styled(Bold)`
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
`

export const IconBox = styled.div<{ $present: boolean }>`
  background-color: ${(p) =>
    p.$present ? colors.status.success : colors.main.m3};
  border-radius: 50%;
  box-shadow: ${(p) =>
    p.$present
      ? `0 0 0 2px ${colors.status.success}`
      : `0 0 0 2px ${colors.main.m3}`};
  border: 2px solid ${colors.grayscale.g0};
`

const StatusDot = styled.div<{ $present: boolean }>`
  width: 12px;
  flex-shrink: 0;
  margin-left: ${defaultMargins.s};
  height: 12px;
  border-radius: 50%;
  background-color: ${(p) =>
    p.$present ? colors.status.success : colors.accents.a8lightBlue};
`

export default React.memo(function StaffListItem({
  unitOrGroup,
  name,
  id,
  present,
  type,
  occupancyEffect
}: Staff & { unitOrGroup: UnitOrGroup }) {
  const theme = useTheme()

  const link = (
    type === 'external'
      ? routes.externalStaffAttendance(unitOrGroup, id)
      : routes.staffAttendance(unitOrGroup, id)
  ).value

  return (
    <StaffBox data-qa={`staff-${id}`} key={id}>
      <AttendanceLinkBox to={link} data-qa="staff-link">
        <IconBox $present={present}>
          <RoundIcon
            content={farUser}
            textColor={colors.grayscale.g0}
            color={present ? colors.status.success : colors.main.m3}
            size="XL"
          />
        </IconBox>
        <StaffBoxInfo>
          <StaffName data-qa="employee-name">{name}</StaffName>
          {present && occupancyEffect && (
            <RoundIcon
              content="K"
              active={true}
              color={theme.colors.accents.a3emerald}
              size="s"
            />
          )}
        </StaffBoxInfo>
        <StatusDot $present={present} />
      </AttendanceLinkBox>
    </StaffBox>
  )
})
