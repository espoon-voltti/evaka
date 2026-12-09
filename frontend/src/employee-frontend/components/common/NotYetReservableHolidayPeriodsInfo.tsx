// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'
import styled from 'styled-components'

import type { HolidayPeriod } from 'lib-common/generated/api-types/holidayperiod'
import { InfoBox } from 'lib-components/molecules/MessageBoxes'
import { defaultMargins } from 'lib-components/white-space'

import { useTranslation } from '../../state/i18n'

export default React.memo(function NotYetReservableHolidayPeriodsInfo({
  periods,
  existingCanBeRemoved
}: {
  periods: HolidayPeriod[]
  existingCanBeRemoved: boolean
}) {
  const { i18n } = useTranslation()
  const t = i18n.holidayPeriods.notYetReservable

  if (periods.length === 0) return null

  return (
    <InfoBox
      message={
        <>
          <span>{t.intro}</span>
          <PeriodList>
            {periods.map(({ id, period, reservationsOpenOn }) => (
              <li key={id}>
                <strong>{period.format()}</strong> –{' '}
                {t.reservationsOpenOn(reservationsOpenOn)}
              </li>
            ))}
          </PeriodList>
          {existingCanBeRemoved && <span>{t.existingCanBeRemoved}</span>}
        </>
      }
      data-qa="not-yet-reservable-holiday-periods-info"
    />
  )
})

const PeriodList = styled.ul`
  margin: ${defaultMargins.s} 0;
  padding-left: ${defaultMargins.m};
`
