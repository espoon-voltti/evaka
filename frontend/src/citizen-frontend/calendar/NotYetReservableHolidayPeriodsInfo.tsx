// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'
import styled from 'styled-components'

import { formatPersonName } from 'lib-common/names'
import { InfoBox } from 'lib-components/molecules/MessageBoxes'
import { defaultMargins } from 'lib-components/white-space'

import { useTranslation } from '../localization'

import type { NotYetReservableHolidayPeriod } from './utils'

export default React.memo(function NotYetReservableHolidayPeriodsInfo({
  periods
}: {
  periods: NotYetReservableHolidayPeriod[]
}) {
  const i18n = useTranslation()
  const t = i18n.calendar.notYetReservableHolidayPeriods

  if (periods.length === 0) return null

  return (
    <InfoBox
      message={
        <>
          <span>{t.intro}</span>
          <PeriodList>
            {periods.map(
              ({
                period,
                reservationsOpenOn,
                children,
                affectsAllChildren
              }) => (
                <li key={period.start.formatIso()}>
                  <strong>{period.format()}</strong>
                  {!affectsAllChildren && (
                    <span translate="no">
                      {' '}
                      (
                      {children
                        .map((child) => formatPersonName(child, 'FirstFirst'))
                        .join(', ')}
                      )
                    </span>
                  )}{' '}
                  – {t.reservationsOpenOn(reservationsOpenOn)}
                </li>
              )
            )}
          </PeriodList>
          <strong>{t.saveNormally}</strong>
          <br />
          <span>{t.reminder}</span>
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
