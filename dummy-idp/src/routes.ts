// SPDX-FileCopyrightText: 2017-2025 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

// oxlint-disable no-console

import * as crypto from 'node:crypto'
import * as fs from 'node:fs'

import type express from 'express'

import { config } from './config'
import { defaultDataset } from './default-dataset'
import type { Html } from './html'
import { html } from './html'
import type { MockVtjDataset } from './model'
import {
  mockVtjDatasetSchema,
  sfiSamlAttrs,
  sfiSamlAttrUrns,
  toSfiSamlAttrs
} from './model'
import {
  createLoginResponse,
  createLogoutResponseUrl,
  isValidRedirectSignature,
  parseSamlRequest
} from './saml'
import { VtjStore } from './vtj-store'

const store = new VtjStore(mockVtjDatasetSchema.parse(defaultDataset))

let preTestModeSnapshot: MockVtjDataset | null = null

export const clearUsers: express.RequestHandler = (_, res) => {
  store.clear()
  res.sendStatus(200)
}

export const enterTestMode: express.RequestHandler = (_, res) => {
  preTestModeSnapshot = store.snapshot()
  res.sendStatus(200)
}

export const exitTestMode: express.RequestHandler = (_, res) => {
  if (preTestModeSnapshot) {
    store.clear()
    store.upsert(preTestModeSnapshot)
    preTestModeSnapshot = null
  }
  res.sendStatus(200)
}

export const upsertUser: express.RequestHandler = (req, res) => {
  store.upsert(mockVtjDatasetSchema.parse(req.body))
  res.sendStatus(200)
}

export const getVtjPerson: express.RequestHandler = (req, res) => {
  const person = store.get(req.params.ssn)
  if (!person) {
    res.sendStatus(404)
    return
  }
  res.json(person)
}

const idpIssuer = 'dummy-idp'
const idpSessionIndex = '1'
const idpPrivateKey = crypto.createPrivateKey(
  fs.readFileSync(config.IDP_PRIVATE_KEY_PATH)
)
const spPublicKey = crypto.createPublicKey(
  fs.readFileSync(config.SP_PUBLIC_CERT_PATH)
)

// responds with an HTML form page that captures SAML state from query parameters using hidden inputs
const renderSamlFormPage = (
  req: express.Request,
  res: express.Response,
  params: { uri: string; bodyHtml: Html }
) => {
  // Preserve SAML state in hidden input fields
  const samlStateInputs = ['SAMLRequest', 'RelayState']
    .map((key) => [key, req.query[key] ?? ''] as [string, string])
    .map(
      ([key, value]) =>
        html`<input type="hidden" name="${key}" value="${value.toString()}" />`
    )

  res.contentType('text/html').send(`
<!DOCTYPE html>
<html lang="fi">
<head>
  <meta charset="UTF-8">
  <link rel="icon" href="data:image/png;base64,iVBORw0KGgo="> <!-- this disables favicon.ico requests -->
  <style>
  html {
    font-size: 20px;
  }
  button {
    font-size: 150%;
  }
  pre {
    font-size: 70%;
    margin: 0;
  }
  small {
    color: #777;
    font-style: italic;
  }
  table {
    border-collapse: collapse;
  }
  td {
    padding: 0.5em;
    border: 1px solid #ccc;
    vertical-align: top;
  }
  </style>
  <title>dummy-idp</title>
</head>
<body>
  <h1>Devausympäristön Suomi.fi-kirjautuminen</h1>
  <form action="${encodeURI(params.uri)}" method="get">
${samlStateInputs.join('\n')}
${params.bodyHtml.toString()}
  </form>
</body>
</html>
`)
}

// Responds with a confirmation page that lists SAML attributes for the current user.
// This is a bit similar to how real Suomi.fi works after you finish the actual authentication
const confirmHandler: express.RequestHandler = (req, res) => {
  const user = req.session.user
  if (!user) throw new Error('No user found')

  const attrValues = toSfiSamlAttrs(user.person)
  const attrs = sfiSamlAttrUrns.map((urn) => {
    const value = attrValues[urn]
    const friendlyName = sfiSamlAttrs[urn]
    return html`<tr>
      <td>
        <strong>${friendlyName}</strong><br />
        <pre>${urn}</pre>
      </td>
      <td>${value}</td>
    </tr>`
  })

  return renderSamlFormPage(req, res, {
    uri: `${req.baseUrl}/idp/sso-login-finish`,
    bodyHtml: html`
      <button name="action" value="login" type="submit">Jatka</button>
      <button
        name="action"
        value="destroy"
        formaction="${req.baseUrl}/idp/sso"
        type="submit"
      >
        Vaihda käyttäjää
      </button>
      <h2>Välitettävät tiedot:</h2>
      <table>
        ${attrs}
      </table>
    `
  })
}

export const samlSingleSignOnRoute: express.RequestHandler = (
  req,
  res,
  next
) => {
  console.log('SSO endpoint called')
  if (req.session.user) {
    void confirmHandler(req, res, next)
  } else {
    const defaultSsn = '070644-937X'
    const persons = store
      .list()
      .slice()
      .sort((a, b) =>
        a.socialSecurityNumber.localeCompare(b.socialSecurityNumber)
      )
    const inputs = persons
      .map((person) => {
        const ssn = person.socialSecurityNumber
        if (!ssn) return ''
        const checked = ssn === defaultSsn ? 'checked' : ''
        const count = store.dependantCount(ssn)
        const commentText =
          person.comment ?? (count > 0 ? `${count} huollettavaa` : '')
        const commentHtml = commentText
          ? html`<small>(${commentText})</small>`
          : ''
        return html`<div>
          <input
            type="radio"
            id="${ssn}"
            name="ssn"
            value="${ssn}"
            required
            ${checked}
          />
          <label for="${ssn}">
            <span style="font-family: monospace; user-select: all">${ssn}</span
            >: ${person.firstNames} ${person.lastName} ${commentHtml}
          </label>
        </div>`
      })
      .filter((line) => !!line)

    return renderSamlFormPage(req, res, {
      uri: `${req.baseUrl}/idp/sso-login-confirm`,
      bodyHtml: html`
        <div style="margin-bottom: 20px">
          <button type="submit">Kirjaudu</button>
        </div>
        ${inputs}
      `
    })
  }
}

export const samlSingleSignOnConfirmRoute: express.RequestHandler = (
  req,
  res,
  next
) => {
  const ssn = typeof req.query.ssn === 'string' ? req.query.ssn : ''
  const person = store.get(ssn)
  if (!person) throw new Error(`No person with ssn ${ssn}`)
  req.session.user = {
    nameId: crypto.randomUUID(),
    person
  }
  void confirmHandler(req, res, next)
}

const readSamlRequest = (req: express.Request) => {
  const { SAMLRequest, RelayState } = req.query
  if (typeof SAMLRequest !== 'string') throw new Error('No SAMLRequest found')
  const samlRequest = parseSamlRequest(SAMLRequest)
  if (samlRequest.issuer !== config.SP_ENTITY_ID)
    throw new Error(`Unexpected SAML issuer ${samlRequest.issuer}`)
  return {
    samlRequest,
    relayState: typeof RelayState === 'string' ? RelayState : undefined
  }
}

export const samlSingleSignOnFinishRoute: express.RequestHandler = (
  req,
  res
) => {
  console.log('SSO finish endpoint called')
  const user = req.session.user
  if (!user) {
    res.sendStatus(401)
    return
  }
  const { samlRequest, relayState } = readSamlRequest(req)
  const samlResponse = createLoginResponse({
    idpPrivateKey,
    spPublicKey,
    issuer: idpIssuer,
    audience: config.SP_ENTITY_ID,
    destination: config.SP_SSO_CALLBACK_URL,
    inResponseTo: samlRequest.id,
    nameId: user.nameId,
    sessionIndex: idpSessionIndex,
    attributes: toSfiSamlAttrs(user.person)
  })
  res.contentType('text/html').send(
    html`<!DOCTYPE html>
      <html lang="fi">
        <head>
          <meta charset="UTF-8" />
          <title>dummy-idp</title>
        </head>
        <body>
          <form method="post" action="${config.SP_SSO_CALLBACK_URL}">
            <input
              type="hidden"
              name="SAMLResponse"
              value="${Buffer.from(samlResponse).toString('base64')}"
            />
            <input
              type="hidden"
              name="RelayState"
              value="${relayState ?? ''}"
            />
          </form>
          <script>
            document.forms[0].submit()
          </script>
        </body>
      </html>`.toString()
  )
}

export const samlSingleLogoutRoute: express.RequestHandler = (
  req,
  res,
  next
) => {
  console.log('SLO endpoint called')
  const { samlRequest, relayState } = readSamlRequest(req)
  const rawQuery = req.originalUrl.slice(req.originalUrl.indexOf('?') + 1)
  if (!isValidRedirectSignature(rawQuery, spPublicKey))
    throw new Error('Invalid SAML request signature')
  const user = req.session.user
  if (
    !user ||
    samlRequest.nameId !== user.nameId ||
    samlRequest.sessionIndex !== idpSessionIndex
  )
    throw new Error('SAML logout request does not match the IDP session')

  req.session.destroy((err) => {
    if (err) {
      next(err)
      return
    }
    res.redirect(
      createLogoutResponseUrl({
        idpPrivateKey,
        issuer: idpIssuer,
        destination: config.SP_SLO_CALLBACK_URL,
        inResponseTo: samlRequest.id,
        relayState
      })
    )
  })
}
