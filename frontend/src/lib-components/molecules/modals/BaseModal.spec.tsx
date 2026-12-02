// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

import BaseModal, { PlainModal } from './BaseModal'

describe('BaseModal accessible name', () => {
  it('uses the title when there is one', () => {
    render(
      <BaseModal title="Poissaolo" close={() => undefined} closeLabel="Sulje">
        <div>body</div>
      </BaseModal>
    )
    expect(screen.getByRole('dialog', { name: 'Poissaolo' })).toBeTruthy()
  })

  it('uses aria-label when there is no title', () => {
    render(
      <BaseModal
        aria-label="Poissaolon merkintä"
        close={() => undefined}
        closeLabel="Sulje"
      >
        <div>body</div>
      </BaseModal>
    )
    expect(
      screen.getByRole('dialog', { name: 'Poissaolon merkintä' })
    ).toBeTruthy()
  })
})

describe('PlainModal accessible name', () => {
  it('uses the heading that aria-labelledby points to', () => {
    render(
      <PlainModal
        margin="auto"
        onEscapeKey={() => undefined}
        aria-labelledby="heading"
      >
        <h1 id="heading">Varaukset</h1>
      </PlainModal>
    )
    expect(screen.getByRole('dialog', { name: 'Varaukset' })).toBeTruthy()
  })
})
