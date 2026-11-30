// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'
import styled from 'styled-components'
import { Link } from 'wouter'

import type { AttendanceChild } from 'lib-common/generated/api-types/attendance'
import type { DaycareId } from 'lib-common/generated/api-types/shared'
import { useQueryResult } from 'lib-common/query'
import { colors } from 'lib-common/themes/evaka-theme'
import RoundIcon from 'lib-components/atoms/RoundIcon'
import { FixedSpaceRow } from 'lib-components/layout/flex-helpers'
import { faChild, faComments, faPen } from 'lib-icons'

import { routes } from '../App'
import { renderResult } from '../async-rendering'
import { useTranslation } from '../common/i18n'
import { unitInfoQuery } from '../units/queries'

interface Props {
  unitId: DaycareId
  groupHasNotes: boolean
  child: AttendanceChild
}

export default React.memo(function ChildButtons({
  unitId,
  groupHasNotes,
  child
}: Props) {
  const { i18n } = useTranslation()

  const unitInfoResponse = useQueryResult(unitInfoQuery({ unitId: unitId }))
  const noteFound =
    child.dailyNote !== null || child.stickyNotes.length > 0 || groupHasNotes
  return renderResult(unitInfoResponse, (unit) => (
    <IconWrapper>
      <FixedSpaceRow
        $spacing="52px"
        $fullWidth
        $maxWidth="56px"
        $justifyContent="center"
      >
        {unit.features.includes('MOBILE_MESSAGING') ? (
          <Link
            to={routes.childMessages(unitId, child.id).value}
            data-qa="link-child-messages"
          >
            <RoundIcon
              content={faComments}
              color={colors.main.m2}
              size="XL"
              label={i18n.childButtons.messages}
            />
          </Link>
        ) : (
          <></>
        )}
        <Link
          to={routes.childNotes(unitId, child.id).value}
          data-qa="link-child-daycare-daily-note"
        >
          <RoundIcon
            content={faPen}
            color={colors.main.m2}
            size="XL"
            label={i18n.common.dailyNotes}
            bubble={noteFound}
            data-qa="daily-note-icon"
          />
        </Link>
        <Link
          to={routes.childSensitiveInfo(unitId, child.id).value}
          data-qa="link-child-sensitive-info"
        >
          <RoundIcon
            content={faChild}
            color={colors.main.m2}
            size="XL"
            label={i18n.common.information}
          />
        </Link>
      </FixedSpaceRow>
    </IconWrapper>
  ))
})

const IconWrapper = styled.div`
  display: flex;
  justify-content: center;
  margin-top: 36px;
`
