// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import styled from 'styled-components'

import { colors } from 'lib-common/themes/evaka-theme'
import { defaultMargins } from 'lib-components/white-space'

export const ReasoningCard = styled.div<{
  $state?: 'active' | 'inactive' | 'warning'
}>`
  border: 1px solid ${colors.grayscale.g35};
  border-left: 4px solid
    ${(p) =>
      p.$state === 'inactive'
        ? colors.grayscale.g15
        : p.$state === 'warning'
          ? colors.status.warning
          : colors.main.m1};
  border-radius: 4px;
  padding: ${defaultMargins.m};
`

export const LanguageGrid = styled.div<{ $singleColumn?: boolean }>`
  display: grid;
  grid-template-columns: ${(p) => (p.$singleColumn ? '1fr' : '1fr 1fr')};
  gap: ${defaultMargins.L};
`

export const PreWrap = styled.span`
  white-space: pre-wrap;
`

export const CollapsibleHeader = styled.button`
  background: none;
  border: none;
  cursor: pointer;
  padding: 0;
  font-size: 1rem;
  font-weight: 600;
  color: ${colors.main.m2};
  display: flex;
  align-items: center;
  gap: ${defaultMargins.xs};
`
