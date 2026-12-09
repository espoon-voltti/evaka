// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import classNames from 'classnames'
import React, { useCallback, useMemo, useState } from 'react'
import styled from 'styled-components'

import FiniteDateRange from 'lib-common/finite-date-range'
import { boolean, localDateRange, localTimeRange } from 'lib-common/form/fields'
import {
  array,
  chained,
  mapped,
  object,
  oneOf,
  required,
  union,
  value
} from 'lib-common/form/form'
import type { BoundForm, BoundFormShape } from 'lib-common/form/hooks'
import {
  useForm,
  useFormElem,
  useFormElems,
  useFormField,
  useFormUnion
} from 'lib-common/form/hooks'
import type { Form, StateOf } from 'lib-common/form/types'
import { combine, ValidationSuccess } from 'lib-common/form/types'
import type { ChildServiceNeedInfo } from 'lib-common/generated/api-types/absence'
import type { HolidayPeriod } from 'lib-common/generated/api-types/holidayperiod'
import type {
  Child,
  DailyReservationRequest
} from 'lib-common/generated/api-types/reservations'
import type { ChildId } from 'lib-common/generated/api-types/shared'
import LocalDate from 'lib-common/local-date'
import { useQueryResult } from 'lib-common/query'
import type { Repetition } from 'lib-common/reservations'
import { colors } from 'lib-common/themes/evaka-theme'
import UnderRowStatusIcon from 'lib-components/atoms/StatusIcon'
import { IconOnlyButton } from 'lib-components/atoms/buttons/IconOnlyButton'
import { cancelMutation } from 'lib-components/atoms/buttons/MutateButton'
import { SelectF } from 'lib-components/atoms/dropdowns/Select'
import { CheckboxF } from 'lib-components/atoms/form/Checkbox'
import { InputFieldUnderRow } from 'lib-components/atoms/form/InputField'
import { TimeInputF } from 'lib-components/atoms/form/TimeInput'
import { FixedSpaceRow } from 'lib-components/layout/flex-helpers'
import { PersonName } from 'lib-components/molecules/PersonNames'
import { DateRangePickerF } from 'lib-components/molecules/date-picker/DateRangePicker'
import { MutateFormModal } from 'lib-components/molecules/modals/FormModal'
import { fontWeights, H2, Label, Light } from 'lib-components/typography'
import { defaultMargins, Gap } from 'lib-components/white-space'
import type { Translations } from 'lib-customizations/employee'
import { faUserMinus } from 'lib-icons'
import { faPlus, faTrash } from 'lib-icons'

import { useTranslation } from '../../../state/i18n'
import { renderResult } from '../../async-rendering'
import NotYetReservableHolidayPeriodsInfo from '../../common/NotYetReservableHolidayPeriodsInfo'
import { childServiceNeedsQuery, postReservationsMutation } from '../queries'

interface Props {
  onClose: () => void
  child: Child
  notYetReservableHolidayPeriods: HolidayPeriod[]
  unitId: string
  normalOperationDays: number[]
  shiftCareOperationDays: number[] | undefined
}

const reservableDates = new FiniteDateRange(
  LocalDate.todayInSystemTz(),
  LocalDate.todayInSystemTz().addYears(1)
)
const ranges = array(required(localTimeRange()))
const reservation = union({
  timeRanges: ranges,
  absent: value<true>(),
  notYetReservable: value<true>()
})

const weekDay = chained(
  object({
    index: value<number>(),
    enabled: boolean(),
    times: reservation
  }),
  (form, state) =>
    state.enabled
      ? form
          .shape()
          .times.validate(state.times)
          .map((times) => ({
            index: state.index,
            times
          }))
      : ValidationSuccess.of(undefined)
)

const irregularDay = object({
  date: value<LocalDate>(),
  times: reservation
})

const reservationForm = mapped(
  object({
    dateRange: required(localDateRange()),
    repetition: required(oneOf<Repetition>()),
    dailyTimes: reservation,
    weeklyTimes: mapped(array(weekDay), (output) =>
      output.flatMap((value) => (value !== undefined ? [value] : []))
    ),
    irregularTimes: array(irregularDay)
  }),
  (output) =>
    (childId: ChildId): DailyReservationRequest[] => {
      const dates = [...output.dateRange.dates()]
      switch (output.repetition) {
        case 'DAILY': {
          const dailyTimes = output.dailyTimes
          if (dailyTimes.branch === 'notYetReservable') {
            return []
          }
          return dates.map((date) => {
            if (dailyTimes.branch === 'absent') {
              return { type: 'ABSENT', childId, date }
            }
            return {
              type: 'RESERVATIONS',
              childId,
              date,
              reservation: dailyTimes.value[0],
              secondReservation: dailyTimes.value[1] ?? null
            }
          })
        }
        case 'WEEKLY':
          return dates
            .map((date) => {
              const weekDay = output.weeklyTimes.find(
                (d) => d.index === date.getIsoDayOfWeek()
              )
              if (
                weekDay === undefined ||
                weekDay.times.branch === 'notYetReservable'
              ) {
                return undefined
              }
              if (weekDay.times.branch === 'absent') {
                return { type: 'ABSENT' as const, childId, date }
              }
              return {
                type: 'RESERVATIONS' as const,
                childId,
                date,
                reservation: weekDay.times.value[0],
                secondReservation: weekDay.times.value[1] ?? null
              }
            })
            .flatMap((value) => (value !== undefined ? [value] : []))
        case 'IRREGULAR':
          return output.irregularTimes
            .filter((irregularDay) =>
              output.dateRange.includes(irregularDay.date)
            )
            .flatMap(({ date, times }) => {
              if (times.branch === 'notYetReservable') {
                return []
              }
              if (times.branch === 'absent') {
                return { type: 'ABSENT' as const, childId, date }
              }
              return {
                type: 'RESERVATIONS' as const,
                childId,
                date,
                reservation: times.value[0],
                secondReservation: times.value[1] ?? null
              }
            })
      }
    }
)

function repetitionOptions(i18n: Translations) {
  return [
    {
      value: 'DAILY' as const,
      domValue: 'DAILY',
      label: i18n.unit.attendanceReservations.reservationModal.repetitions.DAILY
    },
    {
      value: 'WEEKLY' as const,
      domValue: 'WEEKLY',
      label:
        i18n.unit.attendanceReservations.reservationModal.repetitions.WEEKLY
    },
    {
      value: 'IRREGULAR' as const,
      domValue: 'IRREGULAR',
      label:
        i18n.unit.attendanceReservations.reservationModal.repetitions.IRREGULAR
    }
  ]
}

function initialState(
  initialStart: LocalDate | null,
  initialEnd: LocalDate | null,
  i18n: Translations
): StateOf<typeof reservationForm> {
  return {
    dateRange: localDateRange.fromDates(initialStart, initialEnd, {
      minDate: reservableDates.start,
      maxDate: reservableDates.end
    }),
    repetition: {
      domValue: 'DAILY' as const,
      options: repetitionOptions(i18n)
    },
    dailyTimes: {
      branch: 'timeRanges',
      state: [
        {
          startTime: '',
          endTime: ''
        }
      ]
    },
    weeklyTimes: [],
    irregularTimes: []
  }
}

type ReservationFormTimes = {
  dailyTimes: StateOf<
    ReturnType<(typeof reservationForm)['shape']>['dailyTimes']
  >
  weeklyTimes: StateOf<
    ReturnType<(typeof reservationForm)['shape']>['weeklyTimes']
  >
  irregularTimes: StateOf<
    ReturnType<(typeof reservationForm)['shape']>['irregularTimes']
  >
}

function resetTimes(
  dates: LocalDate[],
  isNotYetReservable: (date: LocalDate) => boolean
): StateOf<typeof reservation> {
  return dates.length > 0 && dates.every(isNotYetReservable)
    ? { branch: 'notYetReservable', state: true }
    : { branch: 'timeRanges', state: [{ startTime: '', endTime: '' }] }
}

function resetDailyTimes(
  validDates: LocalDate[],
  isNotYetReservable: (date: LocalDate) => boolean
): ReservationFormTimes {
  return {
    dailyTimes: resetTimes(validDates, isNotYetReservable),
    weeklyTimes: [],
    irregularTimes: []
  }
}

function resetWeeklyTimes(
  includedWeekDays: number[],
  validDates: LocalDate[],
  isNotYetReservable: (date: LocalDate) => boolean
): ReservationFormTimes {
  return {
    dailyTimes: {
      branch: 'timeRanges',
      state: []
    },
    weeklyTimes: includedWeekDays.map((dayIndex) => ({
      index: dayIndex,
      enabled: true,
      times: resetTimes(
        validDates.filter((date) => date.getIsoDayOfWeek() === dayIndex),
        isNotYetReservable
      )
    })),
    irregularTimes: []
  }
}

function resetIrregularTimes(
  validDates: LocalDate[],
  isNotYetReservable: (date: LocalDate) => boolean
): ReservationFormTimes {
  return {
    dailyTimes: {
      branch: 'timeRanges',
      state: []
    },
    weeklyTimes: [],
    irregularTimes: validDates.map((date) => ({
      date,
      times: resetTimes([date], isNotYetReservable)
    }))
  }
}

export default React.memo(function ReservationModalSingleChild(props: Props) {
  const childServiceNeeds = useQueryResult(
    childServiceNeedsQuery({
      childId: props.child.id,
      from: LocalDate.todayInSystemTz()
    })
  )

  return renderResult(childServiceNeeds, (serviceNeeds) => (
    <ReservationForm {...props} childServiceNeeds={serviceNeeds} />
  ))
})

interface ReservationFormProps extends Props {
  childServiceNeeds: ChildServiceNeedInfo[]
}

const ReservationForm = React.memo(function ReservationForm({
  onClose,
  child,
  notYetReservableHolidayPeriods,
  normalOperationDays,
  shiftCareOperationDays,
  childServiceNeeds
}: ReservationFormProps) {
  const { i18n, lang } = useTranslation()

  const getIncludedDaysForRange = useCallback(
    (selectedRange: FiniteDateRange): number[] => {
      const allowedDays = new Set<number>()

      for (const serviceNeed of childServiceNeeds) {
        if (!serviceNeed.validDuring.overlaps(selectedRange)) continue

        const hasShiftCare = serviceNeed.shiftCare !== 'NONE'
        const operationDays =
          hasShiftCare && shiftCareOperationDays
            ? shiftCareOperationDays
            : normalOperationDays

        for (const day of operationDays) {
          allowedDays.add(day)
        }
      }

      return Array.from(allowedDays).sort((a, b) => a - b)
    },
    [childServiceNeeds, normalOperationDays, shiftCareOperationDays]
  )

  const isDateValidForReservation = useMemo(() => {
    const normalOperationDaysSet = new Set(normalOperationDays)
    const shiftCareOperationDaysSet = shiftCareOperationDays
      ? new Set(shiftCareOperationDays)
      : undefined
    return (date: LocalDate): boolean => {
      const serviceNeed = childServiceNeeds.find((sn) =>
        sn.validDuring.includes(date)
      )

      if (!serviceNeed) return false

      const dayOfWeek = date.getIsoDayOfWeek()
      const hasShiftCare = serviceNeed.shiftCare !== 'NONE'

      if (hasShiftCare && shiftCareOperationDaysSet) {
        return shiftCareOperationDaysSet.has(dayOfWeek)
      } else {
        return normalOperationDaysSet.has(dayOfWeek)
      }
    }
  }, [childServiceNeeds, normalOperationDays, shiftCareOperationDays])

  const isNotYetReservable = useCallback(
    (date: LocalDate) =>
      notYetReservableHolidayPeriods.some(({ period }) =>
        period.includes(date)
      ),
    [notYetReservableHolidayPeriods]
  )

  const form = useForm(
    reservationForm,
    () => initialState(LocalDate.todayInSystemTz(), null, i18n),
    i18n.validationErrors,
    {
      onUpdate: (prevState, nextState, form) => {
        const shape = form.shape()
        const prev = combine(
          shape.repetition.validate(prevState.repetition),
          shape.dateRange.validate(prevState.dateRange)
        )
        const next = combine(
          shape.repetition.validate(nextState.repetition),
          shape.dateRange.validate(nextState.dateRange)
        )
        if (!next.isValid) return nextState
        const [repetition, selectedRange] = next.value
        const validDates = [...selectedRange.dates()].filter(
          isDateValidForReservation
        )

        if (!prev.isValid) {
          let resetState: ReservationFormTimes
          switch (repetition) {
            case 'DAILY':
              resetState = resetDailyTimes(validDates, isNotYetReservable)
              break
            case 'WEEKLY':
              resetState = resetWeeklyTimes(
                getIncludedDaysForRange(selectedRange),
                validDates,
                isNotYetReservable
              )
              break
            case 'IRREGULAR':
              resetState = resetIrregularTimes(validDates, isNotYetReservable)
              break
          }
          return {
            ...nextState,
            ...resetState
          }
        }

        const [prevRepetition, prevDateRange] = prev.value
        if (
          selectedRange !== undefined &&
          (prevRepetition !== repetition ||
            prevDateRange === undefined ||
            !prevDateRange.isEqual(selectedRange))
        ) {
          let resetState: ReservationFormTimes
          switch (repetition) {
            case 'DAILY':
              resetState = resetDailyTimes(validDates, isNotYetReservable)
              break
            case 'WEEKLY':
              resetState = resetWeeklyTimes(
                getIncludedDaysForRange(selectedRange),
                validDates,
                isNotYetReservable
              )
              break
            case 'IRREGULAR':
              resetState = resetIrregularTimes(validDates, isNotYetReservable)
              break
          }
          return {
            ...nextState,
            ...resetState
          }
        }
        return nextState
      }
    }
  )

  const repetition = useFormField(form, 'repetition')
  const dateRange = useFormField(form, 'dateRange')
  const dailyTimes = useFormField(form, 'dailyTimes')
  const weeklyTimes = useFormElems(useFormField(form, 'weeklyTimes'))
  const irregularTimes = useFormElems(useFormField(form, 'irregularTimes'))

  const dateRangeValue = dateRange.isValid() ? dateRange.value() : undefined
  const includedDays = useMemo(
    () =>
      dateRangeValue ? getIncludedDaysForRange(dateRangeValue) : undefined,
    [dateRangeValue, getIncludedDaysForRange]
  )

  const [showAllErrors, setShowAllErrors] = useState(false)

  return (
    <MutateFormModal
      mobileFullScreen
      title={i18n.unit.attendanceReservations.reservationModal.title}
      resolveMutation={postReservationsMutation}
      resolveAction={() => {
        if (!form.isValid()) {
          setShowAllErrors(true)
          return cancelMutation
        } else {
          const reservationRequests = form.value()(child.id)
          return { body: reservationRequests }
        }
      }}
      onSuccess={onClose}
      resolveLabel={i18n.common.confirm}
      rejectAction={onClose}
      rejectLabel={i18n.common.cancel}
    >
      <H2>
        {i18n.unit.attendanceReservations.reservationModal.selectedChildren}
      </H2>
      <div>
        <PersonName person={child} format="Last First" />
      </div>

      <H2>{i18n.unit.attendanceReservations.reservationModal.repetition}</H2>
      <Label>{i18n.common.select}</Label>
      <SelectF bind={repetition} data-qa="repetition" />

      <H2>{i18n.unit.attendanceReservations.reservationModal.dateRange}</H2>
      <Label>
        {i18n.unit.attendanceReservations.reservationModal.dateRangeLabel}
      </Label>
      <DateRangePickerF
        bind={dateRange}
        locale={lang}
        hideErrorsBeforeTouched={!showAllErrors}
        data-qa="reservation-date-range"
      />
      {dateRangeValue !== undefined && (
        <NotYetReservableHolidayPeriodsInfo
          periods={notYetReservableHolidayPeriods.filter(({ period }) =>
            period.overlaps(dateRangeValue)
          )}
          existingCanBeRemoved={false}
        />
      )}
      <Gap $size="m" />

      <TimeInputGrid>
        {repetition.value() === 'DAILY' ? (
          includedDays !== undefined ? (
            <ReservationTimes
              label={
                <Label>{`${
                  i18n.common.datetime.weekdaysShort[includedDays[0] - 1]
                }-${
                  i18n.common.datetime.weekdaysShort[
                    includedDays[includedDays.length - 1] - 1
                  ]
                }`}</Label>
              }
              bind={dailyTimes}
              showAllErrors={showAllErrors}
            />
          ) : (
            <MissingDateRange>
              {
                i18n.unit.attendanceReservations.reservationModal
                  .missingDateRange
              }
            </MissingDateRange>
          )
        ) : repetition.value() === 'WEEKLY' ? (
          includedDays !== undefined && weeklyTimes.length > 0 ? (
            weeklyTimes.map((times, index) =>
              includedDays.includes(index + 1) ? (
                <WeeklyTimeInputs
                  key={index}
                  bind={times}
                  index={index}
                  showAllErrors={showAllErrors}
                />
              ) : null
            )
          ) : (
            <MissingDateRange>
              {
                i18n.unit.attendanceReservations.reservationModal
                  .missingDateRange
              }
            </MissingDateRange>
          )
        ) : repetition.value() === 'IRREGULAR' ? (
          irregularTimes.length > 0 ? (
            irregularTimes.map((irregularTimesElem, index) => (
              <IrregularTimeInputs
                key={index}
                bind={irregularTimesElem}
                index={index}
                showAllErrors={showAllErrors}
              />
            ))
          ) : (
            <MissingDateRange>
              {
                i18n.unit.attendanceReservations.reservationModal
                  .missingDateRange
              }
            </MissingDateRange>
          )
        ) : null}
      </TimeInputGrid>
    </MutateFormModal>
  )
})

const WeeklyTimeInputs = React.memo(function WeeklyTimeInputs({
  bind,
  index,
  showAllErrors
}: {
  bind: BoundForm<typeof weekDay>
  index: number
  showAllErrors: boolean
}) {
  const { i18n } = useTranslation()

  const enabled = useFormField(bind, 'enabled')
  const times = useFormField(bind, 'times')

  const enabledCheckbox = (
    <CheckboxF
      label={i18n.common.datetime.weekdaysShort[index]}
      bind={enabled}
    />
  )
  if (times.state.branch === 'notYetReservable') {
    return (
      <ReservationTimes
        label={<Label>{i18n.common.datetime.weekdaysShort[index]}</Label>}
        bind={times}
        showAllErrors={showAllErrors}
      />
    )
  }
  return enabled.value() ? (
    <ReservationTimes
      key={`day-${index}`}
      label={enabledCheckbox}
      bind={times}
      showAllErrors={showAllErrors}
    />
  ) : (
    <>
      {enabledCheckbox}
      <div />
      <div />
    </>
  )
})

const IrregularTimeInputs = React.memo(function IrregularTimeInputs({
  bind,
  index,
  showAllErrors
}: {
  bind: BoundForm<typeof irregularDay>
  index: number
  showAllErrors: boolean
}) {
  const { i18n, lang } = useTranslation()

  const date = bind.state.date
  const times = useFormField(bind, 'times')

  return (
    <>
      {index !== 0 && date.getIsoDayOfWeek() === 1 ? <Separator /> : null}
      {index === 0 || date.getIsoDayOfWeek() === 1 ? (
        <Week>
          {i18n.common.datetime.week} {date.getIsoWeek()}
        </Week>
      ) : null}
      <ReservationTimes
        label={<Label>{date.format('EEEEEE d.M.', lang)}</Label>}
        bind={times}
        showAllErrors={showAllErrors}
      />
    </>
  )
})

const TimeInputs = React.memo(function TimeInputs({
  label,
  bind,
  showAllErrors,
  onAbsent
}: {
  label: React.JSX.Element
  bind: BoundForm<typeof ranges>
  showAllErrors: boolean
  onAbsent: () => void
}) {
  const { i18n } = useTranslation()

  const timeRange = useFormElem(bind, 0)
  const extraTimeRange = useFormElem(bind, 1)

  if (timeRange === undefined) {
    throw new Error('At least one time range expected')
  }

  return (
    <>
      {label}
      <TimeRangeInput bind={timeRange} showAllErrors={showAllErrors} />
      <DayButtons>
        <IconOnlyButton
          icon={faUserMinus}
          data-qa="set-absent-button"
          onClick={onAbsent}
          aria-label="Merkitse poissaolevaksi"
        />
        {!extraTimeRange ? (
          <IconOnlyButton
            icon={faPlus}
            data-qa="add-new-reservation-timerange"
            onClick={() =>
              bind.update((prev) => [...prev, { startTime: '', endTime: '' }])
            }
            aria-label={i18n.common.addNew}
          />
        ) : (
          <div />
        )}
      </DayButtons>
      {extraTimeRange ? (
        <>
          <div />
          <TimeRangeInput bind={extraTimeRange} showAllErrors={showAllErrors} />
          <IconOnlyButton
            icon={faTrash}
            onClick={() => bind.update((prev) => prev.slice(0, 1))}
            aria-label={i18n.common.remove}
          />
        </>
      ) : null}
    </>
  )
})

const ReservationTimes = React.memo(function ReservationTimes({
  label,
  bind,
  showAllErrors
}: {
  label: React.JSX.Element
  bind: BoundForm<typeof reservation>
  showAllErrors: boolean
}) {
  const { i18n } = useTranslation()
  const { branch, form } = useFormUnion(bind)

  const onAbsent = () => {
    bind.update(() => ({
      branch: 'absent',
      state: true
    }))
  }

  switch (branch) {
    case 'absent':
      return (
        <>
          {label}
          <span>Poissa</span>
          <div>
            <IconOnlyButton
              icon={faUserMinus}
              data-qa="set-present-button"
              onClick={() =>
                bind.update(() => ({
                  branch: 'timeRanges',
                  state: [{ startTime: '', endTime: '' }]
                }))
              }
              aria-label="Merkitse poissaolevaksi"
            />
          </div>
        </>
      )
    case 'timeRanges':
      return (
        <TimeInputs
          label={label}
          bind={form}
          showAllErrors={showAllErrors}
          onAbsent={onAbsent}
        />
      )
    case 'notYetReservable':
      return (
        <>
          {label}
          <span data-qa="not-yet-reservable">
            {i18n.unit.attendanceReservations.reservationModal.notYetReservable}
          </span>
          <div />
        </>
      )
  }
})

const TimeRangeInput = React.memo(function TimeRangeInput({
  bind,
  showAllErrors
}: {
  bind: BoundFormShape<
    {
      startTime: string
      endTime: string
    },
    {
      startTime: Form<unknown, string, string, unknown>
      endTime: Form<unknown, string, string, unknown>
    }
  >
  showAllErrors: boolean
}) {
  const [touched, setTouched] = useState([false, false])
  const bothTouched = touched[0] && touched[1]

  const startTime = useFormField(bind, 'startTime')
  const endTime = useFormField(bind, 'endTime')
  const inputInfo = bind.inputInfo()
  return (
    <div>
      <FixedSpaceRow $alignItems="center">
        <TimeInputF
          data-qa="reservation-start-time"
          bind={startTime}
          onBlur={() => setTouched(([_, t]) => [true, t])}
          hideErrorsBeforeTouched={!showAllErrors}
        />
        <span>–</span>
        <TimeInputF
          data-qa="reservation-end-time"
          bind={endTime}
          onBlur={() => setTouched(([t, _]) => [t, true])}
          hideErrorsBeforeTouched={!showAllErrors}
        />
      </FixedSpaceRow>
      {inputInfo !== undefined && (showAllErrors || bothTouched) ? (
        <InputFieldUnderRow className={classNames(inputInfo.status)}>
          <span>{inputInfo.text}</span>
          <UnderRowStatusIcon status={inputInfo?.status} />
        </InputFieldUnderRow>
      ) : undefined}
    </div>
  )
})

const TimeInputGrid = styled.div`
  display: grid;
  grid-template-columns: max-content max-content auto;
  grid-column-gap: ${defaultMargins.s};
  grid-row-gap: ${defaultMargins.s};
  align-items: center;
`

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

const MissingDateRange = styled(Light)`
  grid-column-start: 1;
  grid-column-end: 4;
`
const DayButtons = styled.div`
  display: flex;
  flex-direction: row;
  gap: ${defaultMargins.s}; // <- counteracts the negative 6px margin icon buttons have
`
