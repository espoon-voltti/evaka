// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useCallback } from 'react'

import { localDateRange, string } from 'lib-common/form/fields'
import {
  mapped,
  object,
  required,
  transformed,
  validated,
  value
} from 'lib-common/form/form'
import { useForm, useFormFields } from 'lib-common/form/hooks'
import { ValidationError, ValidationSuccess } from 'lib-common/form/types'
import type {
  AssistanceFactor,
  AssistanceFactorResponse,
  AssistanceFactorUpdate
} from 'lib-common/generated/api-types/assistance'
import type { ChildId } from 'lib-common/generated/api-types/shared'
import {
  cancelMutation,
  first,
  second,
  useSelectMutation
} from 'lib-common/query'
import type { UUID } from 'lib-common/types'
import { Button } from 'lib-components/atoms/buttons/Button'
import { MutateButton } from 'lib-components/atoms/buttons/MutateButton'
import { InputFieldF } from 'lib-components/atoms/form/InputField'
import { Td, Tr } from 'lib-components/layout/Table'
import { FixedSpaceRow } from 'lib-components/layout/flex-helpers'
import { DateRangePickerF } from 'lib-components/molecules/date-picker/DateRangePicker'

import { useTranslation } from '../../../state/i18n'
import { getStatusLabelByDateRange } from '../../../utils/date'
import StatusLabel from '../../common/StatusLabel'
import {
  createAssistanceFactorMutation,
  updateAssistanceFactorMutation
} from '../queries'

const assistanceFactorForm = transformed(
  object({
    capacityFactor: validated(mapped(string(), Number.parseFloat), (number) =>
      Number.isFinite(number) && number >= 0.0 ? undefined : 'format'
    ),
    validDuring: required(localDateRange()),
    allRows: value<AssistanceFactorResponse[]>(),
    ignoredId: value<UUID | undefined>()
  }),
  ({ capacityFactor, validDuring, allRows, ignoredId }) => {
    if (
      allRows.some(
        ({ data }) =>
          data.id !== ignoredId && data.validDuring.overlaps(validDuring)
      )
    ) {
      return ValidationError.of('overlap' as const)
    }
    const success: AssistanceFactorUpdate = { capacityFactor, validDuring }
    return ValidationSuccess.of(success)
  }
)

interface Props {
  childId: ChildId
  assistanceFactor?: AssistanceFactor
  allRows: AssistanceFactorResponse[]
  saving: boolean
  onSavingChange: (saving: boolean) => void
  onClose: () => void
}

export const AssistanceFactorForm = React.memo(function AssistanceFactorForm({
  childId,
  assistanceFactor: initialData,
  allRows,
  saving,
  onSavingChange,
  onClose
}: Props) {
  const { i18n, lang } = useTranslation()

  const form = useForm(
    assistanceFactorForm,
    () => ({
      capacityFactor: initialData?.capacityFactor.toString() ?? '',
      validDuring: localDateRange.fromRange(initialData?.validDuring),
      allRows,
      ignoredId: initialData?.id
    }),
    {
      ...i18n.validationErrors,
      ...i18n.childInformation.assistance.validationErrors
    }
  )
  const { capacityFactor, validDuring } = useFormFields(form)

  const [mutation, selectArgs] = useSelectMutation(
    () => (initialData ? second(initialData) : first()),
    [
      createAssistanceFactorMutation,
      () => ({ child: childId, body: form.value() })
    ],
    [
      updateAssistanceFactorMutation,
      (assistanceFactor) => ({
        childId,
        id: assistanceFactor.id,
        body: form.value()
      })
    ]
  )
  const onClick = useCallback(() => {
    const args = selectArgs()
    if (args !== cancelMutation) {
      onSavingChange(true)
    }
    return args
  }, [selectArgs, onSavingChange])
  const onFailure = useCallback(() => {
    onSavingChange(false)
  }, [onSavingChange])

  return (
    <Tr data-qa="assistance-factor-form">
      <Td>
        <InputFieldF
          bind={capacityFactor}
          type="number"
          hideErrorsBeforeTouched={true}
          data-qa="capacity-factor"
        />
      </Td>
      <Td>
        <DateRangePickerF
          bind={validDuring}
          locale={lang}
          data-qa="valid-during"
          info={form.inputInfo()}
        />
      </Td>
      <Td />
      <Td>
        {validDuring.isValid() ? (
          <StatusLabel
            status={getStatusLabelByDateRange({
              startDate: validDuring.value().start,
              endDate: validDuring.value().end
            })}
          />
        ) : undefined}
      </Td>
      <Td>
        <FixedSpaceRow $justifyContent="flex-end" $spacing="m">
          <Button
            appearance="inline"
            onClick={onClose}
            text={i18n.common.cancel}
            disabled={saving}
            data-qa="cancel"
          />
          <MutateButton
            appearance="inline"
            mutation={mutation}
            onClick={onClick}
            onSuccess={onClose}
            onFailure={onFailure}
            text={i18n.common.save}
            disabled={!form.isValid()}
            data-qa="save"
          />
        </FixedSpaceRow>
      </Td>
    </Tr>
  )
})
