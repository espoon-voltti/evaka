// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { describe, expect, it } from 'vitest'

import DateRange from 'lib-common/date-range'
import type {
  ChildDocumentType,
  DocumentTemplateSummary
} from 'lib-common/generated/api-types/document'
import type {
  DocumentProcessStepId,
  DocumentTemplateId
} from 'lib-common/generated/api-types/shared'
import LocalDate from 'lib-common/local-date'

import type { ProcessStep } from './process-steps'
import { findStepGaps, processValidity } from './process-steps'

const today = LocalDate.of(2027, 1, 1)

const template = (
  validity: DateRange,
  published = true
): DocumentTemplateSummary => ({
  id: crypto.randomUUID() as DocumentTemplateId,
  name: 'template',
  type: 'OTHER_DECISION',
  placementTypes: [],
  language: 'FI',
  validity,
  published,
  process: null,
  documentCount: 0
})

const step = (
  stepNumber: number,
  type: ChildDocumentType,
  templates: DocumentTemplateSummary[]
): ProcessStep => ({
  id: crypto.randomUUID() as DocumentProcessStepId,
  step: stepNumber,
  type,
  documentShortName: 'asiakirja',
  templates
})

const range = (start: LocalDate, end: LocalDate | null) =>
  new DateRange(start, end)

describe('findStepGaps', () => {
  it('finds no gaps when every step is covered', () => {
    const steps = [
      step(1, 'HEARING_INVITATION', [
        template(range(LocalDate.of(2026, 8, 1), null))
      ]),
      step(2, 'OTHER_DECISION', [
        template(range(LocalDate.of(2026, 8, 1), LocalDate.of(2027, 7, 31))),
        template(range(LocalDate.of(2027, 8, 1), null))
      ])
    ]
    expect(findStepGaps(steps, today)).toEqual([])
  })

  it('finds an open-ended gap after a later step ends', () => {
    const steps = [
      step(1, 'HEARING_INVITATION', [
        template(range(LocalDate.of(2026, 8, 1), null))
      ]),
      step(2, 'OTHER_DECISION', [
        template(range(LocalDate.of(2026, 8, 1), LocalDate.of(2027, 7, 31))),
        template(range(LocalDate.of(2027, 8, 1), null), false)
      ])
    ]
    expect(findStepGaps(steps, today)).toEqual([
      { step: 2, range: range(LocalDate.of(2027, 8, 1), null) }
    ])
  })

  it('finds a gap between two versions and ignores the past', () => {
    const steps = [
      step(1, 'HEARING_INVITATION', [
        template(range(LocalDate.of(2025, 1, 1), LocalDate.of(2027, 12, 31)))
      ]),
      step(2, 'OTHER_DECISION', [
        template(range(LocalDate.of(2026, 3, 1), LocalDate.of(2027, 2, 28))),
        template(range(LocalDate.of(2027, 4, 1), null))
      ])
    ]
    expect(findStepGaps(steps, today)).toEqual([
      {
        step: 2,
        range: range(LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 31))
      }
    ])
  })

  it('reports no gap where the first step itself is not available', () => {
    const steps = [
      step(1, 'HEARING_INVITATION', [
        template(range(LocalDate.of(2027, 6, 1), null))
      ]),
      step(2, 'OTHER_DECISION', [
        template(range(LocalDate.of(2027, 6, 1), null))
      ])
    ]
    expect(findStepGaps(steps, today)).toEqual([])
  })

  it('finds a gap between two versions of the first step', () => {
    const steps = [
      step(1, 'HEARING_INVITATION', [
        template(range(LocalDate.of(2026, 8, 1), LocalDate.of(2027, 5, 31))),
        template(range(LocalDate.of(2027, 7, 1), null))
      ]),
      step(2, 'OTHER_DECISION', [
        template(range(LocalDate.of(2026, 8, 1), null))
      ])
    ]
    expect(findStepGaps(steps, today)).toEqual([
      {
        step: 1,
        range: range(LocalDate.of(2027, 6, 1), LocalDate.of(2027, 6, 30))
      }
    ])
  })

  it('finds a later step that starts after the first one', () => {
    const steps = [
      step(1, 'HEARING_INVITATION', [
        template(range(LocalDate.of(2027, 3, 1), null))
      ]),
      step(2, 'OTHER_DECISION', [
        template(range(LocalDate.of(2027, 4, 1), null))
      ])
    ]
    expect(findStepGaps(steps, today)).toEqual([
      {
        step: 2,
        range: range(LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 31))
      }
    ])
  })

  it('reports nothing after the first step has ended', () => {
    const steps = [
      step(1, 'HEARING_INVITATION', [
        template(range(LocalDate.of(2026, 8, 1), LocalDate.of(2027, 7, 31)))
      ]),
      step(2, 'OTHER_DECISION', [
        template(range(LocalDate.of(2026, 8, 1), null))
      ])
    ]
    expect(findStepGaps(steps, today)).toEqual([])
  })
})

describe('processValidity', () => {
  it('is the periods when every step has a published template', () => {
    const steps = [
      step(1, 'HEARING_INVITATION', [
        template(range(LocalDate.of(2026, 8, 1), null))
      ]),
      step(2, 'OTHER_DECISION', [
        template(range(LocalDate.of(2026, 9, 1), LocalDate.of(2027, 7, 31))),
        template(range(LocalDate.of(2027, 8, 1), LocalDate.of(2027, 12, 31))),
        template(range(LocalDate.of(2028, 3, 1), null), false)
      ])
    ]
    expect(processValidity(steps)).toEqual([
      range(LocalDate.of(2026, 9, 1), LocalDate.of(2027, 12, 31))
    ])
  })
})
