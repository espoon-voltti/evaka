// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useCallback } from 'react'

import { localDateRange } from 'lib-common/form/fields'
import type { OneOfOption } from 'lib-common/form/form'
import {
  object,
  oneOf,
  required,
  transformed,
  value
} from 'lib-common/form/form'
import { useForm, useFormFields } from 'lib-common/form/hooks'
import { ValidationError, ValidationSuccess } from 'lib-common/form/types'
import type {
  OtherAssistanceMeasure,
  OtherAssistanceMeasureResponse,
  OtherAssistanceMeasureType,
  OtherAssistanceMeasureUpdate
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
import { SelectF } from 'lib-components/atoms/dropdowns/Select'
import { Td, Tr } from 'lib-components/layout/Table'
import { FixedSpaceRow } from 'lib-components/layout/flex-helpers'
import { DateRangePickerF } from 'lib-components/molecules/date-picker/DateRangePicker'
import { otherAssistanceMeasureTypes } from 'lib-customizations/employee'

import type { Translations } from '../../../state/i18n'
import { useTranslation } from '../../../state/i18n'
import { getStatusLabelByDateRange } from '../../../utils/date'
import StatusLabel from '../../common/StatusLabel'
import {
  createOtherAssistanceMeasureMutation,
  updateOtherAssistanceMeasureMutation
} from '../queries'

const otherAssistanceMeasureForm = transformed(
  object({
    type: required(oneOf<OtherAssistanceMeasureType>()),
    validDuring: required(localDateRange()),
    allRows: value<OtherAssistanceMeasureResponse[]>(),
    ignoredId: value<UUID | undefined>()
  }),
  ({ type, validDuring, allRows, ignoredId }) => {
    if (
      allRows.some(
        ({ data }) =>
          data.id !== ignoredId &&
          data.type === type &&
          data.validDuring.overlaps(validDuring)
      )
    ) {
      return ValidationError.of('overlap' as const)
    }
    const success: OtherAssistanceMeasureUpdate = { type, validDuring }
    return ValidationSuccess.of(success)
  }
)

interface Props {
  childId: ChildId
  otherAssistanceMeasure?: OtherAssistanceMeasure
  allRows: OtherAssistanceMeasureResponse[]
  saving: boolean
  onSavingChange: (saving: boolean) => void
  onClose: () => void
}

const typeOptions = (
  i18n: Translations
): OneOfOption<OtherAssistanceMeasureType>[] =>
  otherAssistanceMeasureTypes.map((type) => ({
    value: type,
    domValue: type,
    label:
      i18n.childInformation.assistance.types.otherAssistanceMeasureType[type]
  }))

export const OtherAssistanceMeasureForm = React.memo(
  function OtherAssistanceMeasureForm({
    childId,
    otherAssistanceMeasure: initialData,
    allRows,
    saving,
    onSavingChange,
    onClose
  }: Props) {
    const { i18n, lang } = useTranslation()

    const form = useForm(
      otherAssistanceMeasureForm,
      () => ({
        type: {
          domValue: initialData?.type ?? otherAssistanceMeasureTypes[0],
          options: typeOptions(i18n)
        },
        validDuring: localDateRange.fromRange(initialData?.validDuring),
        allRows,
        ignoredId: initialData?.id
      }),
      {
        ...i18n.validationErrors,
        ...i18n.childInformation.assistance.validationErrors
      }
    )
    const { type, validDuring } = useFormFields(form)

    const [mutation, selectArgs] = useSelectMutation(
      () => (initialData ? second(initialData) : first()),
      [
        createOtherAssistanceMeasureMutation,
        () => ({ child: childId, body: form.value() })
      ],
      [
        updateOtherAssistanceMeasureMutation,
        (otherAssistanceMeasure) => ({
          childId,
          id: otherAssistanceMeasure.id,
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
      <Tr data-qa="other-assistance-measure-form">
        <Td>
          <DateRangePickerF
            bind={validDuring}
            locale={lang}
            data-qa="valid-during"
            info={form.inputInfo()}
          />
        </Td>
        <Td>
          <SelectF data-qa="type" bind={type} />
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
  }
)
