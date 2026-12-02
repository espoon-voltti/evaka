// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React from 'react'
import styled from 'styled-components'

import type { BoundForm } from 'lib-common/form/hooks'
import { useFormElems, useFormField } from 'lib-common/form/hooks'
import { colors } from 'lib-common/themes/evaka-theme'
import { scrollIntoViewSoftKeyboard } from 'lib-common/utils/scrolling'
import { fontWeights, Label } from 'lib-components/typography'
import { defaultMargins } from 'lib-components/white-space'

import { useLang, useTranslation } from '../../localization'

import { Day } from './TimeInputs'
import { type irregularDay, type irregularTimes } from './form'

export interface IrregularRepetitionTimeInputGridProps {
  bind: BoundForm<typeof irregularTimes>
  showAllErrors: boolean
}

export default React.memo(function IrregularRepetitionTimeInputGrid({
  bind,
  showAllErrors
}: IrregularRepetitionTimeInputGridProps) {
  const irregularDays = useFormElems(bind)
  return (
    <>
      {irregularDays.map((irregularDay, index) => {
        const date = irregularDay.state.date
        return (
          <IrregularDay
            key={`shift-care-${date.formatIso()}`}
            bind={irregularDay}
            index={index}
            showAllErrors={showAllErrors}
          />
        )
      })}
    </>
  )
})

const IrregularDay = React.memo(function IrregularDay({
  bind,
  index,
  showAllErrors
}: {
  bind: BoundForm<typeof irregularDay>
  index: number
  showAllErrors: boolean
}) {
  const i18n = useTranslation()
  const [lang] = useLang()
  const date = bind.state.date

  const day = useFormField(bind, 'day')

  return (
    <div data-qa={`time-input-${date.formatIso()}`}>
      {index !== 0 && date.getIsoDayOfWeek() === 1 ? <Separator /> : null}
      {index === 0 || date.getIsoDayOfWeek() === 1 ? (
        <Week>
          {i18n.common.datetime.week} {date.getIsoWeek()}
        </Week>
      ) : null}
      <Day
        bind={day}
        label={
          <Label
            aria-label={`${date.formatExotic('eeee do MMMM', lang).toString()}`}
          >
            {date.format('EEEEEE d.M.', lang)}
          </Label>
        }
        showAllErrors={showAllErrors}
        dataQaPrefix={`irregular-${date.formatIso()}`}
        onFocus={(ev) => {
          scrollIntoViewSoftKeyboard(ev.target)
        }}
      />
    </div>
  )
})

const Week = styled.div`
  color: ${colors.main.m1};
  font-weight: ${fontWeights.semibold};
  grid-column-start: 1;
  grid-column-end: 4;
`

const Separator = styled.div`
  border-top: 2px dotted ${colors.grayscale.g15};
  margin: ${defaultMargins.s} 0;
  grid-column-start: 1;
  grid-column-end: 4;
`
