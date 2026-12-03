// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import orderBy from 'lodash/orderBy'

import DateRange from 'lib-common/date-range'
import type {
  ChildDocumentType,
  DocumentProcess,
  DocumentTemplateSummary
} from 'lib-common/generated/api-types/document'
import type { DocumentProcessStepId } from 'lib-common/generated/api-types/shared'
import type LocalDate from 'lib-common/local-date'

export interface ProcessStep {
  id: DocumentProcessStepId
  step: number
  type: ChildDocumentType
  documentShortName: string
  templates: DocumentTemplateSummary[]
}

/** The steps of a process with the templates placed in each */
export function processSteps(
  process: DocumentProcess,
  templates: DocumentTemplateSummary[]
): ProcessStep[] {
  return orderBy(process.steps, (s) => s.stepNumber).map((step) => ({
    id: step.id,
    step: step.stepNumber,
    type: step.type,
    documentShortName: step.documentShortName,
    templates: orderBy(
      templates.filter((t) => t.process?.stepId === step.id),
      [(t) => t.validity.start, (t) => t.name],
      ['desc', 'asc']
    )
  }))
}

export type ProcessStatus =
  | 'DRAFT'
  | 'ACTIVE'
  | 'FUTURE'
  | 'ENDED'
  | 'NOT_VALID'

const publishedValidities = (step: ProcessStep | undefined): DateRange[] =>
  step?.templates.filter((t) => t.published).map((t) => t.validity) ?? []

const covers = (ranges: DateRange[], date: LocalDate) =>
  ranges.some((r) => r.includes(date))

/** Every date where a range starts or ends, as the starts of the periods between them */
const periodStarts = (ranges: DateRange[], from: LocalDate | null) =>
  orderBy(
    [
      ...(from ? [from] : []),
      ...ranges.flatMap((r) => [r.start, ...(r.end ? [r.end.addDays(1)] : [])])
    ].filter((d) => !from || !d.isBefore(from)),
    (d) => d.formatIso()
  ).filter((d, i, all) => i === 0 || !d.isEqual(all[i - 1]))

/** Joins the periods (start, end) where the predicate holds into ranges */
function collectPeriods(
  starts: LocalDate[],
  end: LocalDate | null,
  predicate: (date: LocalDate) => boolean
): DateRange[] {
  const ranges: DateRange[] = []
  starts.forEach((start, i) => {
    if (end && start.isAfter(end)) return
    if (!predicate(start)) return
    const next = starts[i + 1]?.subDays(1) ?? null
    const periodEnd = end && (!next || next.isAfter(end)) ? end : next
    const previous = ranges.at(-1)
    if (previous?.end?.addDays(1).isEqual(start)) {
      ranges[ranges.length - 1] = new DateRange(previous.start, periodEnd)
    } else {
      ranges.push(new DateRange(start, periodEnd))
    }
  })
  return ranges
}

/**
 * A process has no validity of its own: it accepts new cases on the days when every step has a
 * published template. This can be several separate periods.
 */
export function processValidity(steps: ProcessStep[]): DateRange[] {
  if (steps.length === 0) return []
  const stepRanges = steps.map(publishedValidities)
  return collectPeriods(periodStarts(stepRanges.flat(), null), null, (date) =>
    stepRanges.every((ranges) => covers(ranges, date))
  )
}

export function processStatus(
  process: DocumentProcess,
  validity: DateRange[],
  today: LocalDate
): ProcessStatus {
  if (!process.published) return 'DRAFT'
  if (validity.length === 0) return 'NOT_VALID'
  if (validity.some((r) => r.includes(today))) return 'ACTIVE'
  if (validity.some((r) => r.start.isAfter(today))) return 'FUTURE'
  return 'ENDED'
}

export type ProcessWarning =
  | { type: 'INCOMPLETE'; lastStepType: ChildDocumentType }
  | { type: 'EMPTY_STEP'; step: number }
  | { type: 'NEVER_VALID' }
  | { type: 'GAP'; step: number; range: DateRange }

/** Types that can't end a process, matching ChildDocumentType.canBeLastStep */
const cannotBeLastStep = new Set<ChildDocumentType>(['HEARING_INVITATION'])

export function processWarnings(
  steps: ProcessStep[],
  today: LocalDate
): ProcessWarning[] {
  const warnings: ProcessWarning[] = []
  const last = steps.at(-1)
  if (last && cannotBeLastStep.has(last.type)) {
    warnings.push({ type: 'INCOMPLETE', lastStepType: last.type })
  }
  steps
    .filter((s) => s.templates.length === 0)
    .forEach((s) => warnings.push({ type: 'EMPTY_STEP', step: s.step }))
  if (
    steps.length > 0 &&
    steps.every((s) => s.templates.length > 0) &&
    processValidity(steps).length === 0
  ) {
    warnings.push({ type: 'NEVER_VALID' })
  }
  findStepGaps(steps, today).forEach((gap) =>
    warnings.push({ type: 'GAP', ...gap })
  )
  return warnings
}

/**
 * Periods from today on, while the first step still opens cases, when a step has no published
 * template. That makes the process stop accepting new cases, or leaves a case unable to continue,
 * which is usually a mistake. The first step may end before the others: that is how a process is
 * ended while its open cases are finished.
 */
export function findStepGaps(
  steps: ProcessStep[],
  today: LocalDate
): { step: number; range: DateRange }[] {
  const first = publishedValidities(steps.find((s) => s.step === 1))
  const starts = periodStarts(steps.flatMap(publishedValidities), today)
  const windowStart = starts.find((date) => covers(first, date))
  if (!windowStart) return []
  const windowEnd = first.some((r) => r.end === null)
    ? null
    : (orderBy(
        first.flatMap((r) => (r.end ? [r.end] : [])),
        (d) => d.formatIso()
      ).at(-1) ?? null)
  const windowStarts = starts.filter((d) => !d.isBefore(windowStart))
  return steps.flatMap((step) => {
    const own = publishedValidities(step)
    return collectPeriods(
      windowStarts,
      windowEnd,
      (date) => !covers(own, date)
    ).map((range) => ({ step: step.step, range }))
  })
}
