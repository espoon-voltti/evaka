// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, { useContext, useState } from 'react'

import type { GroupId } from 'lib-common/generated/api-types/shared'
import LocalDate from 'lib-common/local-date'
import { cancelMutation } from 'lib-common/query'
import { AlertBox } from 'lib-components/molecules/MessageBoxes'
import DatePicker from 'lib-components/molecules/date-picker/DatePicker'
import { MutateFormModal } from 'lib-components/molecules/modals/FormModal'
import { faUtensils } from 'lib-icons'

import { useTranslation } from '../../../../../state/i18n'
import { UIContext } from '../../../../../state/ui'
import { nekkuManualOrderMutation } from '../../../queries'

const nekkuOrderErrorCodes = [
  'orderFreeze',
  'groupNotOpen',
  'notOperationDate',
  'noCustomerType'
] as const

export default React.memo(function NekkuOrderModal({
  groupId,
  groupName
}: {
  groupId: GroupId
  groupName: string
}) {
  const { i18n, lang } = useTranslation()
  const { clearUiMode } = useContext(UIContext)

  const [date, setDate] = useState<LocalDate | null>(null)
  const [error, setError] = useState<string>()

  const lastOrderedDate = (today: LocalDate) =>
    today.addDays(28 - today.getIsoDayOfWeek())

  return (
    <MutateFormModal
      data-qa="nekku-order-modal"
      title={i18n.unit.groups.nekkuOrderModal.title + ' - ' + groupName}
      icon={faUtensils}
      type="info"
      resolveMutation={nekkuManualOrderMutation}
      resolveAction={() =>
        date !== null
          ? {
              groupId: groupId,
              date: date
            }
          : cancelMutation
      }
      resolveLabel={i18n.common.confirm}
      resolveDisabled={date === null}
      onSuccess={clearUiMode}
      onFailure={(failure) => {
        const errorCode = nekkuOrderErrorCodes.find(
          (code) => code === failure.errorCode
        )
        setError(
          errorCode
            ? i18n.unit.groups.nekkuOrderModal.errors[errorCode]
            : i18n.common.error.unknown
        )
      }}
      rejectAction={clearUiMode}
      rejectLabel={i18n.common.cancel}
    >
      <DatePicker
        date={null}
        onChange={(selectedDate) => {
          setDate(selectedDate)
          setError(undefined)
        }}
        minDate={LocalDate.todayInSystemTz().addDays(1)}
        maxDate={lastOrderedDate(LocalDate.todayInSystemTz())}
        locale={lang}
        data-qa="input-order-date"
      />
      {error && <AlertBox message={error} data-qa="nekku-order-error" />}
    </MutateFormModal>
  )
})
