// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { describe, expect, it } from 'vitest'

import { notificationParentPath } from './notification-parent'

describe('notificationParentPath', () => {
  it('maps a child document to its child page', () => {
    expect(notificationParentPath('/child-documents/abc', 'child-1')).toBe(
      '/children/child-1'
    )
    // Document not loaded yet, so the child id is missing
    expect(notificationParentPath('/child-documents/abc')).toBeNull()
    expect(notificationParentPath('/unknown')).toBeNull()
  })
})
