// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { useCallback, useEffect } from 'react'
import { useLocation } from 'wouter'

let navigatedInApp = false
// wouter dispatches this event for every history.pushState call
window.addEventListener('pushState', () => {
  navigatedInApp = true
})

// True when the entry below the current page is not a page of this app visit:
// it is another site, such as the strong authentication provider, or there is
// no entry at all. A reloaded page keeps the entries it already had.
const isOpenedDirectly = () =>
  !navigatedInApp &&
  performance
    .getEntriesByType('navigation')
    .some(
      (entry) =>
        entry instanceof PerformanceNavigationTiming &&
        entry.type === 'navigate'
    )

/**
 * Makes sure that going back from the current page leads to a page of the
 * app. When the page was opened directly, e.g. from a push notification or
 * through strong authentication, `parentPath` becomes the page that the
 * browser's back navigation leads to. `parentPath` is undefined while the
 * parent is not known yet.
 *
 * Returns the action for the page's own return button.
 */
export function useReturnToParent(parentPath: string | undefined): () => void {
  const [, navigate] = useLocation()

  useEffect(() => {
    if (parentPath !== undefined && isOpenedDirectly()) {
      const currentPage =
        window.location.pathname + window.location.search + window.location.hash
      history.replaceState(null, '', parentPath)
      history.pushState(null, '', currentPage)
    }
  }, [parentPath])

  return useCallback(() => {
    if (isOpenedDirectly()) {
      navigate(parentPath ?? '/', { replace: true })
    } else {
      history.back()
    }
  }, [navigate, parentPath])
}
