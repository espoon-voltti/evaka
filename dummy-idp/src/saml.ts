// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import * as crypto from 'node:crypto'
import * as zlib from 'node:zlib'

const samlpNs = 'urn:oasis:names:tc:SAML:2.0:protocol'
const samlNs = 'urn:oasis:names:tc:SAML:2.0:assertion'
const dsigNs = 'http://www.w3.org/2000/09/xmldsig#'
const xencNs = 'http://www.w3.org/2001/04/xmlenc#'
const excC14n = 'http://www.w3.org/2001/10/xml-exc-c14n#'
const rsaSha256 = 'http://www.w3.org/2001/04/xmldsig-more#rsa-sha256'

const assertionLifetimeMs = 60 * 60 * 1000
const maxRequestLength = 100_000

const successStatus =
  '<samlp:Status><samlp:StatusCode Value="urn:oasis:names:tc:SAML:2.0:status:Success"></samlp:StatusCode></samlp:Status>'

export interface SamlRequest {
  id: string
  issuer: string
  nameId: string | undefined
  sessionIndex: string | undefined
}

/**
 * Decodes the SAMLRequest parameter of the HTTP-Redirect binding. Does not check the signature.
 */
export function parseSamlRequest(samlRequest: string): SamlRequest {
  const xml = zlib
    .inflateRawSync(Buffer.from(samlRequest, 'base64'), {
      maxOutputLength: maxRequestLength
    })
    .toString('utf8')
  // XML entities are not decoded, so an ID, entity ID or name ID that has characters that XML
  // escapes (for example an ampersand) does not work
  const elementText = (name: string) =>
    new RegExp(`<(?:\\w+:)?${name}(?:\\s[^<>]*)?>([^<]*)</`).exec(xml)?.[1]

  const id = /\sID="([^"]+)"/.exec(xml)?.[1]
  const issuer = elementText('Issuer')
  if (!id || !issuer) throw new Error('SAML request has no ID or Issuer')
  return {
    id,
    issuer,
    nameId: elementText('NameID'),
    sessionIndex: elementText('SessionIndex')
  }
}

/**
 * Checks the signature of a SAML request that uses the HTTP-Redirect binding. Throws an error if
 * the signature algorithm is not RSA-SHA256.
 *
 * @param rawQuery the query string exactly as received, without the question mark
 */
export function isValidRedirectSignature(
  rawQuery: string,
  spPublicKey: crypto.KeyObject
): boolean {
  const params = new URLSearchParams(rawQuery)
  const signature = params.get('Signature')
  if (!signature) return false
  const signatureAlgorithm = params.get('SigAlg')
  if (signatureAlgorithm !== rsaSha256)
    throw new Error(
      `Unsupported SAML signature algorithm ${signatureAlgorithm}`
    )
  const rawParams = rawQuery.split('&')
  // The SAML bindings specification (3.4.4.1) sets this order. The names are compared decoded,
  // because Express decodes them too: a parameter that the route sees must not skip the check.
  const signedContent = ['SAMLRequest', 'RelayState', 'SigAlg']
    .flatMap(
      (key) => rawParams.find((p) => new URLSearchParams(p).has(key)) ?? []
    )
    .join('&')
  return crypto.verify(
    'sha256',
    Buffer.from(signedContent),
    spPublicKey,
    Buffer.from(signature, 'base64')
  )
}

/**
 * Returns the XML of a signed SAML response that has a signed and encrypted assertion.
 */
export function createLoginResponse(params: {
  idpPrivateKey: crypto.KeyObject
  spPublicKey: crypto.KeyObject
  issuer: string
  audience: string
  destination: string
  inResponseTo: string
  nameId: string
  sessionIndex: string
  attributes: Record<string, string>
}): string {
  const now = new Date()
  const issueInstant = now.toISOString()
  const notOnOrAfter = new Date(
    now.getTime() + assertionLifetimeMs
  ).toISOString()
  const issuer = escapeText(params.issuer)
  const destination = escapeAttribute(params.destination)
  const inResponseTo = escapeAttribute(params.inResponseTo)

  const attributes = Object.entries(params.attributes)
    .map(
      ([name, value]) =>
        `<saml:Attribute Name="${escapeAttribute(name)}" NameFormat="urn:oasis:names:tc:SAML:2.0:attrname-format:uri">` +
        `<saml:AttributeValue>${escapeText(value)}</saml:AttributeValue>` +
        `</saml:Attribute>`
    )
    .join('')
  const assertionId = generateId()
  const assertion = signXml(
    `<saml:Assertion xmlns:saml="${samlNs}" ID="${assertionId}" IssueInstant="${issueInstant}" Version="2.0">` +
      `<saml:Issuer>${issuer}</saml:Issuer>` +
      `<saml:Subject>` +
      `<saml:NameID Format="urn:oasis:names:tc:SAML:2.0:nameid-format:transient">${escapeText(params.nameId)}</saml:NameID>` +
      `<saml:SubjectConfirmation Method="urn:oasis:names:tc:SAML:2.0:cm:bearer">` +
      `<saml:SubjectConfirmationData InResponseTo="${inResponseTo}" NotOnOrAfter="${notOnOrAfter}" Recipient="${destination}"></saml:SubjectConfirmationData>` +
      `</saml:SubjectConfirmation>` +
      `</saml:Subject>` +
      `<saml:Conditions NotBefore="${issueInstant}" NotOnOrAfter="${notOnOrAfter}">` +
      `<saml:AudienceRestriction><saml:Audience>${escapeText(params.audience)}</saml:Audience></saml:AudienceRestriction>` +
      `</saml:Conditions>` +
      `<saml:AuthnStatement AuthnInstant="${issueInstant}" SessionIndex="${escapeAttribute(params.sessionIndex)}">` +
      `<saml:AuthnContext><saml:AuthnContextClassRef>urn:oasis:names:tc:SAML:2.0:ac:classes:unspecified</saml:AuthnContextClassRef></saml:AuthnContext>` +
      `</saml:AuthnStatement>` +
      `<saml:AttributeStatement>${attributes}</saml:AttributeStatement>` +
      `</saml:Assertion>`,
    assertionId,
    params.idpPrivateKey
  )

  const contentKey = crypto.randomBytes(16)
  const iv = crypto.randomBytes(12)
  const cipher = crypto.createCipheriv('aes-128-gcm', contentKey, iv)
  const encryptedAssertion = Buffer.concat([
    iv,
    cipher.update(assertion, 'utf8'),
    cipher.final(),
    cipher.getAuthTag()
  ]).toString('base64')
  const encryptedKey = crypto
    .publicEncrypt(
      {
        key: params.spPublicKey,
        padding: crypto.constants.RSA_PKCS1_OAEP_PADDING,
        oaepHash: 'sha1'
      },
      contentKey
    )
    .toString('base64')

  const responseId = generateId()
  return signXml(
    `<samlp:Response xmlns:samlp="${samlpNs}" Destination="${destination}" ID="${responseId}" InResponseTo="${inResponseTo}" IssueInstant="${issueInstant}" Version="2.0">` +
      `<saml:Issuer xmlns:saml="${samlNs}">${issuer}</saml:Issuer>` +
      successStatus +
      `<saml:EncryptedAssertion xmlns:saml="${samlNs}">` +
      `<xenc:EncryptedData xmlns:xenc="${xencNs}" Type="http://www.w3.org/2001/04/xmlenc#Element">` +
      `<xenc:EncryptionMethod Algorithm="http://www.w3.org/2009/xmlenc11#aes128-gcm"></xenc:EncryptionMethod>` +
      `<KeyInfo xmlns="${dsigNs}"><xenc:EncryptedKey>` +
      `<xenc:EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#rsa-oaep-mgf1p"></xenc:EncryptionMethod>` +
      `<xenc:CipherData><xenc:CipherValue>${encryptedKey}</xenc:CipherValue></xenc:CipherData>` +
      `</xenc:EncryptedKey></KeyInfo>` +
      `<xenc:CipherData><xenc:CipherValue>${encryptedAssertion}</xenc:CipherValue></xenc:CipherData>` +
      `</xenc:EncryptedData>` +
      `</saml:EncryptedAssertion>` +
      `</samlp:Response>`,
    responseId,
    params.idpPrivateKey
  )
}

/**
 * Returns the URL that sends a signed, successful logout response with the HTTP-Redirect binding.
 */
export function createLogoutResponseUrl(params: {
  idpPrivateKey: crypto.KeyObject
  issuer: string
  destination: string
  inResponseTo: string
  relayState: string | undefined
}): string {
  const xml =
    `<samlp:LogoutResponse xmlns:samlp="${samlpNs}" Destination="${escapeAttribute(params.destination)}" ID="${generateId()}" InResponseTo="${escapeAttribute(params.inResponseTo)}" IssueInstant="${new Date().toISOString()}" Version="2.0">` +
    `<saml:Issuer xmlns:saml="${samlNs}">${escapeText(params.issuer)}</saml:Issuer>` +
    successStatus +
    `</samlp:LogoutResponse>`
  const query = new URLSearchParams({
    SAMLResponse: zlib.deflateRawSync(xml).toString('base64'),
    ...(params.relayState ? { RelayState: params.relayState } : {}),
    SigAlg: rsaSha256
  })
  const signature = crypto.sign(
    'sha256',
    Buffer.from(query.toString()),
    params.idpPrivateKey
  )
  query.set('Signature', signature.toString('base64'))
  return `${params.destination}?${query.toString()}`
}

const generateId = () => `_${crypto.randomUUID()}`

/**
 * Adds an enveloped signature after the first Issuer element.
 *
 * @param xml must already be in exclusive canonical form: no self-closing tags, `xmlns` before
 * the other attributes, the attributes in alphabetical order, each namespace declared on the
 * outermost elements that use it, and values escaped with `escapeText` and `escapeAttribute`
 * @param id the ID attribute of the root element
 */
function signXml(
  xml: string,
  id: string,
  privateKey: crypto.KeyObject
): string {
  const digest = crypto.createHash('sha256').update(xml).digest('base64')
  const signedInfo =
    `<SignedInfo xmlns="${dsigNs}">` +
    `<CanonicalizationMethod Algorithm="${excC14n}"></CanonicalizationMethod>` +
    `<SignatureMethod Algorithm="${rsaSha256}"></SignatureMethod>` +
    `<Reference URI="#${id}">` +
    `<Transforms>` +
    `<Transform Algorithm="http://www.w3.org/2000/09/xmldsig#enveloped-signature"></Transform>` +
    `<Transform Algorithm="${excC14n}"></Transform>` +
    `</Transforms>` +
    `<DigestMethod Algorithm="http://www.w3.org/2001/04/xmlenc#sha256"></DigestMethod>` +
    `<DigestValue>${digest}</DigestValue>` +
    `</Reference>` +
    `</SignedInfo>`
  const signatureValue = crypto
    .sign('sha256', Buffer.from(signedInfo), privateKey)
    .toString('base64')
  return xml.replace(
    '</saml:Issuer>',
    `</saml:Issuer><Signature xmlns="${dsigNs}">${signedInfo}<SignatureValue>${signatureValue}</SignatureValue></Signature>`
  )
}

const escapeText = (value: string) =>
  value
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('\r', '&#xD;')

const escapeAttribute = (value: string) =>
  value
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('"', '&quot;')
    .replaceAll('\t', '&#x9;')
    .replaceAll('\n', '&#xA;')
    .replaceAll('\r', '&#xD;')
