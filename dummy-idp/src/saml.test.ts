// SPDX-FileCopyrightText: 2017-2026 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import assert from 'node:assert/strict'
import * as crypto from 'node:crypto'
import { test } from 'node:test'

import type { Profile } from '@node-saml/node-saml'
import { SAML, ValidateInResponseTo } from '@node-saml/node-saml'

import {
  createLoginResponse,
  createLogoutResponseUrl,
  isValidRedirectSignature,
  parseSamlRequest
} from './saml'

const idp = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 })
const sp = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 })
const spPrivateKeyPem = sp.privateKey
  .export({ format: 'pem', type: 'pkcs8' })
  .toString()

const loginCallbackUrl = 'http://sp.test/login/callback'
const logoutCallbackUrl = 'http://sp.test/logout/callback'
const relayStates = ['/path?a=1&b=ä +(*)\'"', '']

const createServiceProvider = () =>
  new SAML({
    acceptedClockSkewMs: 1000,
    audience: 'test-sp',
    callbackUrl: loginCallbackUrl,
    decryptionPvk: spPrivateKeyPem,
    entryPoint: 'http://idp.test/sso',
    idpCert: idp.publicKey.export({ format: 'pem', type: 'spki' }).toString(),
    issuer: 'test-sp',
    logoutUrl: 'http://idp.test/slo',
    privateKey: spPrivateKeyPem,
    signatureAlgorithm: 'sha256',
    validateInResponseTo: ValidateInResponseTo.always,
    wantAssertionsSigned: true,
    wantAuthnResponseSigned: true
  })

const login = async (
  serviceProvider: SAML,
  attributes: Record<string, string> = {}
) => {
  const url = new URL(
    await serviceProvider.getAuthorizeUrlAsync('', undefined, {})
  )
  const request = parseSamlRequest(url.searchParams.get('SAMLRequest') ?? '')
  assert.equal(request.issuer, 'test-sp')
  const response = createLoginResponse({
    idpPrivateKey: idp.privateKey,
    spPublicKey: sp.publicKey,
    issuer: 'test-idp',
    audience: 'test-sp',
    destination: loginCallbackUrl,
    inResponseTo: request.id,
    nameId: 'test-name-id',
    sessionIndex: 'test-session',
    attributes
  })
  const { profile } = await serviceProvider.validatePostResponseAsync({
    SAMLResponse: Buffer.from(response).toString('base64')
  })
  assert.ok(profile)
  return profile
}

const logoutRequestUrl = async (
  serviceProvider: SAML,
  profile: Profile,
  relayState: string
) => new URL(await serviceProvider.getLogoutUrlAsync(profile, relayState, {}))

void test('the service provider accepts a login response', async () => {
  // Non-ASCII characters and XML special characters must arrive unchanged
  const attributes = {
    'urn:oid:2.5.4.42': 'Åke "Äijä" 😀',
    'urn:oid:2.5.4.4': "O'Brien & <Co>"
  }

  // The service provider decrypts the assertion and checks both signatures
  const profile = await login(createServiceProvider(), attributes)

  assert.equal(profile.issuer, 'test-idp')
  assert.equal(profile.nameID, 'test-name-id')
  assert.equal(profile.sessionIndex, 'test-session')
  for (const [name, value] of Object.entries(attributes))
    assert.equal(profile[name], value)
})

for (const relayState of relayStates) {
  void test(`logout works with RelayState "${relayState}"`, async () => {
    // Log in, then let the service provider create a signed logout request
    const serviceProvider = createServiceProvider()
    const profile = await login(serviceProvider)

    const requestUrl = await logoutRequestUrl(
      serviceProvider,
      profile,
      relayState
    )

    // The IDP checks the signature and reads the request
    assert.ok(
      isValidRedirectSignature(requestUrl.search.slice(1), sp.publicKey)
    )
    const request = parseSamlRequest(
      requestUrl.searchParams.get('SAMLRequest') ?? ''
    )
    assert.equal(request.nameId, 'test-name-id')
    assert.equal(request.sessionIndex, 'test-session')

    // The service provider accepts the response and gets its RelayState back
    const responseUrl = new URL(
      createLogoutResponseUrl({
        idpPrivateKey: idp.privateKey,
        issuer: 'test-idp',
        destination: logoutCallbackUrl,
        inResponseTo: request.id,
        relayState: requestUrl.searchParams.get('RelayState') ?? undefined
      })
    )
    // node-saml checks a signature only if the response has one
    assert.ok(responseUrl.searchParams.has('Signature'))
    const { loggedOut } = await serviceProvider.validateRedirectAsync(
      Object.fromEntries(responseUrl.searchParams),
      responseUrl.search.slice(1)
    )
    assert.ok(loggedOut)
    assert.equal(responseUrl.searchParams.get('RelayState') ?? '', relayState)
  })
}

void test('a changed or unsigned logout request has no valid signature', async () => {
  // Start from a correctly signed logout request
  const serviceProvider = createServiceProvider()
  const url = await logoutRequestUrl(
    serviceProvider,
    await login(serviceProvider),
    '/original'
  )

  // Change one copy of it and remove the signature from another
  const changed = new URL(url)
  changed.searchParams.set('RelayState', '/changed')
  const unsigned = new URL(url)
  unsigned.searchParams.delete('Signature')

  for (const { search } of [changed, unsigned])
    assert.equal(isValidRedirectSignature(search.slice(1), sp.publicKey), false)
})

void test('a RelayState with an encoded name does not skip the signature check', async () => {
  // Start from a signed logout request that has no RelayState
  const serviceProvider = createServiceProvider()
  const url = await logoutRequestUrl(
    serviceProvider,
    await login(serviceProvider),
    ''
  )

  // Add a RelayState that the signature does not cover
  assert.equal(
    isValidRedirectSignature(
      `${url.search.slice(1)}&Relay%53tate=%2Fadded`,
      sp.publicKey
    ),
    false
  )
})

void test('an unsupported signature algorithm has an error of its own', async () => {
  // Start from a correctly signed logout request
  const serviceProvider = createServiceProvider()
  const url = await logoutRequestUrl(
    serviceProvider,
    await login(serviceProvider),
    ''
  )

  // Name an algorithm that the IDP does not support
  url.searchParams.set(
    'SigAlg',
    'http://www.w3.org/2001/04/xmldsig-more#rsa-sha512'
  )

  assert.throws(
    () => isValidRedirectSignature(url.search.slice(1), sp.publicKey),
    /Unsupported SAML signature algorithm/
  )
})
