// SPDX-FileCopyrightText: 2017-2024 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import styled from 'styled-components'

import { colors } from 'lib-common/themes/evaka-theme'

import { tabletMin } from '../breakpoints'

export const EnvironmentLabel = styled.div`
  position: fixed;
  left: 0;
  top: 0;
  z-index: 100;
  background-color: ${colors.status.success};
  color: ${colors.grayscale.g100};
  font-size: 24px;
  font-weight: 600;
  padding: 8px 16px;
  min-width: 150px;
  text-align: center;
  border-radius: 0 0 12px 0;

  @media (max-width: ${tabletMin}) {
    font-size: 12px;
    padding: 2px 8px;
    border-radius: 0 0 8px 0;
  }
`
