// SPDX-FileCopyrightText: 2017-2023 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { describe, expect, it } from 'vitest'

import { parseLinks } from './Linkify'

describe('Linkify', () => {
  it('renders text without links as-is', () => {
    expect(parseLinks('foo bar baz')).toEqual([
      { type: 'text', text: 'foo bar baz' }
    ])
  })
  it('renders a sole link', () => {
    expect(parseLinks('https://google.com')).toEqual([
      { type: 'link', href: 'https://google.com/' }
    ])
  })
  it('renders a link in the beginning', () => {
    expect(parseLinks('https://google.com foo bar baz')).toEqual([
      { type: 'link', href: 'https://google.com/' },
      { type: 'text', text: ' foo bar baz' }
    ])
  })
  it('renders a link in the end', () => {
    expect(parseLinks('foo bar baz https://google.com')).toEqual([
      { type: 'text', text: 'foo bar baz ' },
      { type: 'link', href: 'https://google.com/' }
    ])
  })
  it('renders mixed text and links', () => {
    expect(
      parseLinks(
        'foo bar https://google.com baz https://example.com quux xyzzy'
      )
    ).toEqual([
      { type: 'text', text: 'foo bar ' },
      { type: 'link', href: 'https://google.com/' },
      { type: 'text', text: ' baz ' },
      { type: 'link', href: 'https://example.com/' },
      { type: 'text', text: ' quux xyzzy' }
    ])
  })
  it('renders an annotated range as a link and still links bare URLs around it', () => {
    expect(
      parseLinks('see the menu or https://example.com', [
        { type: 'LINK', start: 8, end: 12, url: 'https://google.com/menu' }
      ])
    ).toEqual([
      { type: 'text', text: 'see the ' },
      { type: 'link', href: 'https://google.com/menu', text: 'menu' },
      { type: 'text', text: ' or ' },
      { type: 'link', href: 'https://example.com/' }
    ])
  })
  it('renders a whole text that is one annotated link', () => {
    expect(
      parseLinks('menu', [
        { type: 'LINK', start: 0, end: 4, url: 'https://google.com/' }
      ])
    ).toEqual([{ type: 'link', href: 'https://google.com/', text: 'menu' }])
  })
  it('counts annotation ranges in UTF-16 code units', () => {
    expect(
      parseLinks('🍕 menu', [
        { type: 'LINK', start: 3, end: 7, url: 'https://google.com/' }
      ])
    ).toEqual([
      { type: 'text', text: '🍕 ' },
      { type: 'link', href: 'https://google.com/', text: 'menu' }
    ])
  })
  it('renders an annotation as plain text when it is unsafe or does not fit the text', () => {
    const text = 'see the menu'
    for (const annotation of [
      { start: 8, end: 12, url: 'javascript:alert(1)' },
      { start: 8, end: 13, url: 'https://google.com/' },
      { start: 8, end: 8, url: 'https://google.com/' }
    ]) {
      expect(parseLinks(text, [{ type: 'LINK', ...annotation }])).toEqual([
        { type: 'text', text }
      ])
    }
  })
})
