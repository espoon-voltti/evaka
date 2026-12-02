// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { FocusEventHandler } from 'react'
import styled, { css } from 'styled-components'

import { colors } from 'lib-common/themes/evaka-theme'

export interface DropdownProps<T, E extends HTMLElement> {
  id?: string
  items: readonly T[]
  selectedItem: T | null
  onChange: (item: T | null) => void
  disabled?: boolean
  placeholder?: string
  getItemLabel?: (item: T) => string
  getItemDataQa?: (item: T) => string | undefined
  name?: string
  onFocus?: FocusEventHandler<E>
  fullWidth?: boolean
  'data-qa'?: string
  'aria-label'?: string
  'aria-labelledby'?: string
}

export const borderRadius = '2px'

export const Root = styled.div`
  max-width: 500px;
  border-radius: ${borderRadius};
  border: 2px solid transparent;

  &.active {
    border-color: ${colors.main.m2Active};
  }
  &.full-width {
    width: 100%;
    max-width: initial;
  }
`

export const borderStyles = css`
  border: 1px solid ${colors.grayscale.g70};
  border-radius: ${borderRadius};
`
