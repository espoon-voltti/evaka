// SPDX-FileCopyrightText: 2017-2022 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { toASCII } from 'punycode'

import { LinkifyIt } from 'linkify-it'
import React, { useMemo } from 'react'

import type { MessageContentAnnotation } from 'lib-common/generated/api-types/messaging'

import ExternalLink from './ExternalLink'

export interface Props {
  text: string
  annotations?: MessageContentAnnotation[]
}

export default React.memo(function Linkify({ text, annotations }: Props) {
  const children = useMemo(
    () =>
      parseLinks(text, annotations).map((part, i): React.ReactNode => {
        switch (part.type) {
          case 'text':
            return part.text
          case 'link':
            return (
              <ExternalLink
                key={i}
                newTab
                href={part.href}
                text={part.text ?? part.href}
              />
            )
        }
      }),
    [text, annotations]
  )
  return <>{children}</>
})

type Part =
  | { type: 'text'; text: string }
  | { type: 'link'; href: string; text?: string }

export interface Link {
  start: number
  end: number
  href: string
  /** Whether the link comes from an annotation instead of a URL in the text */
  annotated: boolean
}

/**
 * Returns the links of the text in text order. A link annotation makes its
 * range a link, and a bare URL elsewhere in the text is a link to itself.
 */
export function findLinks(
  text: string,
  annotations: MessageContentAnnotation[] = []
): Link[] {
  const links: Link[] = []
  let lastIndex = 0
  const addBareLinksUntil = (end: number) => {
    for (const match of linkify.match(text.substring(lastIndex, end)) ?? []) {
      const href = parseHttpUrl(match.raw)
      if (href !== undefined) {
        links.push({
          start: lastIndex + match.index,
          end: lastIndex + match.lastIndex,
          href,
          annotated: false
        })
      }
    }
  }
  for (const annotation of annotations) {
    const href = parseHttpUrl(annotation.url)
    // The server validates annotations on save, but a link is only ever
    // rendered when it fits this text and is safe to follow
    if (
      href === undefined ||
      annotation.start < lastIndex ||
      annotation.start >= annotation.end ||
      annotation.end > text.length
    ) {
      continue
    }
    addBareLinksUntil(annotation.start)
    links.push({
      start: annotation.start,
      end: annotation.end,
      href,
      annotated: true
    })
    lastIndex = annotation.end
  }
  addBareLinksUntil(text.length)
  return links
}

/**
 * Splits the text into plain text and links. An annotated link shows its
 * range of the text, and a bare URL shows the URL itself.
 */
export function parseLinks(
  text: string,
  annotations?: MessageContentAnnotation[]
): Part[] {
  const parts: Part[] = []
  let lastIndex = 0
  for (const link of findLinks(text, annotations)) {
    if (link.start !== lastIndex) {
      parts.push({ type: 'text', text: text.substring(lastIndex, link.start) })
    }
    parts.push(
      link.annotated
        ? {
            type: 'link',
            href: link.href,
            text: text.substring(link.start, link.end)
          }
        : { type: 'link', href: link.href }
    )
    lastIndex = link.end
  }
  if (lastIndex !== text.length || parts.length === 0) {
    parts.push({ type: 'text', text: text.substring(lastIndex) })
  }
  return parts
}

/**
 * Returns the URL in normalized form if it is an http or https URL, and
 * undefined otherwise.
 */
export function parseHttpUrl(url: string): string | undefined {
  try {
    const parsedLink = new URL(url)
    if (parsedLink.protocol !== 'http:' && parsedLink.protocol !== 'https:') {
      return undefined
    }
    // prevents IDN homograph attacks; the URL API already
    // converts the hostname to punycode, but not on all browsers
    parsedLink.host = toASCII(parsedLink.host)
    return parsedLink.toString()
  } catch {
    return undefined
  }
}

const linkify = new LinkifyIt({
  fuzzyLink: false
})
  .add('ftp:', null)
  .add('mailto:', null)
  .add('//', null)
