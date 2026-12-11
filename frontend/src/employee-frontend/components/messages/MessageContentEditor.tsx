// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import React, {
  useCallback,
  useId,
  useLayoutEffect,
  useMemo,
  useRef,
  useState
} from 'react'
import styled, { css } from 'styled-components'

import type { MessageContentAnnotation } from 'lib-common/generated/api-types/messaging'
import { colors } from 'lib-common/themes/evaka-theme'
import { findLinks, parseHttpUrl } from 'lib-components/atoms/Linkify'
import { Button } from 'lib-components/atoms/buttons/Button'
import InputField from 'lib-components/atoms/form/InputField'
import FormModal from 'lib-components/molecules/modals/FormModal'
import { Label } from 'lib-components/typography'
import { defaultMargins, Gap } from 'lib-components/white-space'
import { faLink, faPen, faTrash } from 'lib-icons'

import { useTranslation } from '../../state/i18n'

import { adjustAnnotations, setLink } from './message-links'

interface Range {
  start: number
  end: number
}

// The server rejects a message or a draft that has a longer link URL
const linkUrlMaxLength = 2048

const parseLinkUrl = (url: string): string | undefined => {
  const href = parseHttpUrl(url)
  return href !== undefined && href.length <= linkUrlMaxLength
    ? href
    : undefined
}

interface Props {
  content: string
  annotations: MessageContentAnnotation[]
  onChange: (value: {
    content: string
    contentAnnotations: MessageContentAnnotation[]
  }) => void
  'data-qa'?: string
}

/**
 * A text area for message content that shows which parts of the text are
 * links, and lets the writer give a link a visible text of its own.
 */
export default React.memo(function MessageContentEditor({
  content,
  annotations,
  onChange,
  'data-qa': dataQa
}: Props) {
  const { i18n } = useTranslation()
  const textareaRef = useRef<HTMLTextAreaElement>(null)
  const highlightsRef = useRef<HTMLDivElement>(null)
  const popoverRef = useRef<HTMLDivElement>(null)
  const caretAfterRender = useRef<number>(undefined)
  const [selection, setSelection] = useState<Range>()
  const [linkInModal, setLinkInModal] = useState<Range & { url: string }>()

  const links = useMemo(
    () => findLinks(content, annotations),
    [content, annotations]
  )
  const activeLink =
    selection &&
    links.find((l) =>
      selection.start === selection.end
        ? // text typed at an edge of a link stays outside the link, so a
          // caret there is not in the link either
          l.start < selection.start && selection.start < l.end
        : l.start <= selection.start && selection.end <= l.end
    )

  // A text area cannot contain elements, so the links are drawn by a layer
  // under it that lays out the same text
  const syncOverlay = useCallback(() => {
    const textarea = textareaRef.current
    const highlights = highlightsRef.current
    if (!textarea || !highlights) return
    highlights.scrollTop = textarea.scrollTop

    const popover = popoverRef.current
    const mark = highlights.querySelector<HTMLElement>('[data-active]')
    if (!popover || !mark) return
    const top = mark.offsetTop + mark.offsetHeight - textarea.scrollTop
    popover.style.top = `${top}px`
    popover.style.left = `${Math.max(0, Math.min(mark.offsetLeft, textarea.clientWidth - popover.offsetWidth))}px`
    popover.style.visibility =
      top >= 0 && top <= textarea.clientHeight ? 'visible' : 'hidden'
  }, [])

  useLayoutEffect(() => {
    const caret = caretAfterRender.current
    if (caret !== undefined) {
      caretAfterRender.current = undefined
      textareaRef.current?.setSelectionRange(caret, caret)
    }
    syncOverlay()
  })

  const readSelection = (textarea: HTMLTextAreaElement) =>
    setSelection({ start: textarea.selectionStart, end: textarea.selectionEnd })

  const onPaste = (e: React.ClipboardEvent<HTMLTextAreaElement>) => {
    const { selectionStart: start, selectionEnd: end } = e.currentTarget
    const selectedText = content.substring(start, end)
    const pastedText = e.clipboardData.getData('text/plain').trim()
    const url = /\s/.test(pastedText) ? undefined : parseLinkUrl(pastedText)
    if (
      url === undefined ||
      start === end ||
      // a URL pasted over another URL replaces it as text
      parseHttpUrl(selectedText) !== undefined
    ) {
      return
    }
    e.preventDefault()
    onChange(setLink(content, annotations, { start, end }, selectedText, url))
  }

  const openModal = () => {
    const textarea = textareaRef.current
    if (!textarea) return
    const range = activeLink ?? {
      start: textarea.selectionStart,
      end: textarea.selectionEnd
    }
    setLinkInModal({
      start: range.start,
      end: range.end,
      url:
        activeLink?.href ??
        parseHttpUrl(content.substring(range.start, range.end)) ??
        ''
    })
  }

  const saveLink = (text: string, url: string) => {
    if (!linkInModal) return
    const caret = linkInModal.start + text.length
    // Changing the value of a text area moves its caret to the end
    caretAfterRender.current = caret
    setSelection({ start: caret, end: caret })
    setLinkInModal(undefined)
    onChange(setLink(content, annotations, linkInModal, text, url))
  }

  const removeActiveLink = () =>
    onChange({
      content,
      contentAnnotations: annotations.filter(
        (a) => a.start !== activeLink?.start
      )
    })

  return (
    <>
      <Editor
        onBlur={(e) => {
          if (!e.currentTarget.contains(e.relatedTarget)) {
            setSelection(undefined)
          }
        }}
      >
        {/* Keeps the focus and the selection in the text area when a button is clicked */}
        <div onMouseDown={(e) => e.preventDefault()}>
          <Button
            appearance="inline"
            icon={faLink}
            text={i18n.messages.messageEditor.link.title}
            onClick={openModal}
            data-qa="link-button"
          />
        </div>
        <Gap $size="xs" />
        <TextLayers>
          <Highlights ref={highlightsRef} aria-hidden="true">
            {links.map((link, i) => (
              <React.Fragment key={link.start}>
                {content.substring(i === 0 ? 0 : links[i - 1].end, link.start)}
                <mark data-active={link === activeLink ? true : undefined}>
                  {content.substring(link.start, link.end)}
                </mark>
              </React.Fragment>
            ))}
            {content.substring(links.at(-1)?.end ?? 0)}
            {
              // gives a trailing line break of the content its line
              '\n'
            }
          </Highlights>
          <TextArea
            ref={textareaRef}
            value={content}
            onChange={(e) => {
              readSelection(e.target)
              onChange({
                content: e.target.value,
                contentAnnotations: adjustAnnotations(
                  annotations,
                  content,
                  e.target.value,
                  e.target.selectionEnd
                )
              })
            }}
            onSelect={(e) => readSelection(e.currentTarget)}
            onPaste={onPaste}
            onScroll={syncOverlay}
            data-qa={dataQa}
          />
          {activeLink && (
            <LinkPopover
              ref={popoverRef}
              onMouseDown={(e) => e.preventDefault()}
              data-qa="link-popover"
            >
              <LinkUrl data-qa="link-popover-url">{activeLink.href}</LinkUrl>
              <Button
                appearance="inline"
                icon={faPen}
                text={i18n.common.edit}
                onClick={openModal}
                data-qa="edit-link-button"
              />
              {activeLink.annotated && (
                <Button
                  appearance="inline"
                  icon={faTrash}
                  text={i18n.common.remove}
                  onClick={removeActiveLink}
                  data-qa="remove-link-button"
                />
              )}
            </LinkPopover>
          )}
        </TextLayers>
      </Editor>
      {linkInModal && (
        <LinkModal
          initialText={content.substring(linkInModal.start, linkInModal.end)}
          initialUrl={linkInModal.url}
          onSave={saveLink}
          onCancel={() => setLinkInModal(undefined)}
        />
      )}
    </>
  )
})

const LinkModal = React.memo(function LinkModal({
  initialText,
  initialUrl,
  onSave,
  onCancel
}: {
  initialText: string
  initialUrl: string
  onSave: (text: string, url: string) => void
  onCancel: () => void
}) {
  const { i18n } = useTranslation()
  const t = i18n.messages.messageEditor.link
  const textId = useId()
  const urlId = useId()
  const [text, setText] = useState(initialText)
  const [url, setUrl] = useState(initialUrl)

  const href = parseLinkUrl(url.trim())
  const textAsUrl = parseHttpUrl(text.trim())
  // A link that shows one address and leads to another is how phishing
  // links look, so the visible text may be an address only if it is the
  // address of the link
  const textIsMisleading =
    href !== undefined && textAsUrl !== undefined && textAsUrl !== href

  return (
    <FormModal
      title={t.title}
      resolveAction={() => {
        if (href !== undefined) onSave(text === '' ? href : text, href)
      }}
      resolveLabel={i18n.common.save}
      resolveDisabled={href === undefined || textIsMisleading}
      rejectAction={onCancel}
      rejectLabel={i18n.common.cancel}
      data-qa="link-modal"
    >
      <Label htmlFor={textId}>{t.text}</Label>
      <InputField
        id={textId}
        value={text}
        onChange={setText}
        info={
          textIsMisleading
            ? { text: t.misleadingText, status: 'warning' }
            : undefined
        }
        data-qa="link-text-input"
      />
      <Gap $size="s" />
      <Label htmlFor={urlId}>{t.url}</Label>
      <InputField
        id={urlId}
        value={url}
        onChange={setUrl}
        placeholder="https://"
        info={
          url !== '' && href === undefined
            ? { text: t.invalidUrl, status: 'warning' }
            : undefined
        }
        hideErrorsBeforeTouched
        autoFocus={initialText !== ''}
        data-qa="link-url-input"
      />
      {/* FormModal has its buttons outside the form, and a form with two fields submits on enter only if it has a submit control */}
      <input type="submit" hidden />
    </FormModal>
  )
})

const Editor = styled.div`
  display: flex;
  flex-direction: column;
  flex-grow: 1;
`

const TextLayers = styled.div`
  position: relative;
  display: flex;
  flex-direction: column;
  flex-grow: 1;
  min-height: 280px;
  background-color: ${colors.grayscale.g0};
`

// The link highlights are in the right place only if the two layers wrap
// their text in exactly the same way
const textLayer = css`
  margin: 0;
  padding: 2px;
  border: 1px solid ${colors.grayscale.g70};
  font: inherit;
  letter-spacing: inherit;
  white-space: pre-wrap;
  overflow-wrap: break-word;
  scrollbar-gutter: stable;
`

const Highlights = styled.div`
  ${textLayer}
  position: absolute;
  inset: 0;
  overflow: hidden;
  border-color: transparent;
  color: transparent;
  pointer-events: none;

  mark {
    color: transparent;
    background-color: ${colors.main.m4};
    text-decoration: underline ${colors.main.m2};
  }
`

const TextArea = styled.textarea`
  ${textLayer}
  position: relative;
  flex-grow: 1;
  width: 100%;
  resize: none;
  overflow-y: auto;
  background-color: transparent;
`

const LinkPopover = styled.div`
  position: absolute;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: ${defaultMargins.s};
  max-width: 100%;
  padding: ${defaultMargins.xs} ${defaultMargins.s};
  background-color: ${colors.grayscale.g0};
  border: 1px solid ${colors.grayscale.g15};
  border-radius: 4px;
  box-shadow: 0 4px 4px rgba(0, 0, 0, 0.15);
`

const LinkUrl = styled.span`
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
`
