// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

/**
 * The page a child document opened by a push notification should return to,
 * regardless of the history entry before it (which may be the strong-auth login
 * flow).
 *
 * Returns null when the parent cannot be derived.
 */
export function notificationParentPath(
  pathname: string,
  childId?: string
): string | null {
  if (pathname.startsWith('/child-documents/')) {
    // childId is known only once the document has loaded
    return childId ? `/children/${childId}` : null
  }
  return null
}
