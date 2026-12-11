// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { describe, expect, it } from 'vitest'

import type { MessageContentAnnotation } from 'lib-common/generated/api-types/messaging'

import { adjustAnnotations, setLink } from './message-links'

const link = (start: number, end: number): MessageContentAnnotation => ({
  type: 'LINK',
  start,
  end,
  url: 'https://example.com/'
})

describe('adjustAnnotations', () => {
  // The link is "menu" in "see menu now"
  const adjust = (newText: string, caret: number) =>
    adjustAnnotations([link(4, 8)], 'see menu now', newText, caret)

  it('moves a link when text is typed or deleted before it', () => {
    expect(adjust('see the menu now', 8)).toEqual([link(8, 12)])
    expect(adjust('se menu now', 2)).toEqual([link(3, 7)])
  })
  it('grows or shrinks a link when its text is edited', () => {
    expect(adjust('see meenu now', 7)).toEqual([link(4, 9)])
    expect(adjust('see enu now', 4)).toEqual([link(4, 7)])
  })
  it('leaves text typed at either edge of a link outside the link', () => {
    expect(adjust('see xmenu now', 5)).toEqual([link(5, 9)])
    expect(adjust('see menux now', 9)).toEqual([link(4, 8)])
  })
  it('removes a link when its whole text or a range over its edge is deleted', () => {
    expect(adjust('see  now', 4)).toEqual([])
    expect(adjust('senu now', 2)).toEqual([])
    expect(adjust('see meow', 6)).toEqual([])
  })
  it('uses the caret to place an edit that repeats the neighbouring character', () => {
    // "m" typed after the first letter of the link "menu" gives the same
    // text as "m" typed just before the link; only the caret tells them apart
    expect(adjustAnnotations([link(4, 8)], 'see menu', 'see mmenu', 6)).toEqual(
      [link(4, 9)]
    )
    expect(adjustAnnotations([link(4, 8)], 'see menu', 'see mmenu', 5)).toEqual(
      [link(5, 9)]
    )
  })
})

describe('setLink', () => {
  it('replaces the range, links it, and moves the links after it', () => {
    expect(
      setLink(
        'see menu or map',
        [link(12, 15)],
        { start: 4, end: 8 },
        'the menu',
        'https://google.com/'
      )
    ).toEqual({
      content: 'see the menu or map',
      contentAnnotations: [
        { type: 'LINK', start: 4, end: 12, url: 'https://google.com/' },
        link(16, 19)
      ]
    })
  })
  it('removes the links that overlap the range', () => {
    expect(
      setLink(
        'see menu or map',
        [link(0, 3), link(4, 8)],
        { start: 6, end: 11 },
        'nu or',
        'https://google.com/'
      ).contentAnnotations
    ).toEqual([
      link(0, 3),
      { type: 'LINK', start: 6, end: 11, url: 'https://google.com/' }
    ])
  })
})
