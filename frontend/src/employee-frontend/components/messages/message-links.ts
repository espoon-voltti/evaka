// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import type { MessageContentAnnotation } from 'lib-common/generated/api-types/messaging'

/**
 * Returns the annotations of `oldText` moved to where their text is in
 * `newText`, when one edit that left the caret at `caret` turned the old text
 * into the new one. Text typed inside a link becomes part of the link, text
 * typed at either edge of a link stays outside it, and an edit that reaches
 * over an edge of a link removes the link.
 */
export function adjustAnnotations(
  annotations: MessageContentAnnotation[],
  oldText: string,
  newText: string,
  caret: number
): MessageContentAnnotation[] {
  // The text after the caret is never part of the edit. Limiting the common
  // suffix to it places an edit that a plain diff cannot, such as typing "a"
  // next to another "a".
  let suffix = 0
  while (
    suffix < Math.min(newText.length - caret, oldText.length) &&
    oldText[oldText.length - 1 - suffix] ===
      newText[newText.length - 1 - suffix]
  ) {
    suffix++
  }
  let editStart = 0
  while (
    editStart < Math.min(oldText.length, newText.length) - suffix &&
    oldText[editStart] === newText[editStart]
  ) {
    editStart++
  }
  const editEnd = oldText.length - suffix
  const delta = newText.length - oldText.length

  return annotations.flatMap((a) => {
    if (a.end <= editStart) return [a]
    if (a.start >= editEnd) {
      return [{ ...a, start: a.start + delta, end: a.end + delta }]
    }
    const editIsInside = a.start <= editStart && editEnd <= a.end
    return editIsInside && a.end + delta > a.start
      ? [{ ...a, end: a.end + delta }]
      : []
  })
}

/**
 * Replaces the range of the content with `text` and makes it a link to `url`.
 * Annotations that overlap the range are removed.
 */
export function setLink(
  content: string,
  annotations: MessageContentAnnotation[],
  range: { start: number; end: number },
  text: string,
  url: string
): { content: string; contentAnnotations: MessageContentAnnotation[] } {
  const delta = text.length - (range.end - range.start)
  const link: MessageContentAnnotation = {
    type: 'LINK',
    start: range.start,
    end: range.start + text.length,
    url
  }
  return {
    content:
      content.substring(0, range.start) + text + content.substring(range.end),
    contentAnnotations: [
      ...annotations.filter((a) => a.end <= range.start),
      link,
      ...annotations
        .filter((a) => a.start >= range.end)
        .map((a) => ({ ...a, start: a.start + delta, end: a.end + delta }))
    ]
  }
}
