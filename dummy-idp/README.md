<!--
SPDX-FileCopyrightText: 2017-2025 City of Espoo

SPDX-License-Identifier: LGPL-2.1-or-later
-->

# dummy-idp

dummy-idp is a minimalistic SAML identity provider (IDP) for local eVaka development and automated tests.
It implements the small part of the SAML protocol that eVaka needs in `src/saml.ts`.

## Features

- minimalistic IDP functionality that roughly looks a bit like real Suomi.fi SAML authentication
- in-memory user (= "VTJ person") storage, and a simple REST API for clearing/upserting them
- SAML login flow with a user selection page + confirmation page
- SAML logout flow (service provider initiated only)
- in-memory IDP sessions

## SAML login flow

1. Service provider (= eVaka apigw) redirects the user's browser to `/idp/sso`.
2. If there's already an IDP session, goto step 4. If there's no IDP session, a user selection HTML form is rendered.
3. The user selection form is submitted with a button press to `/idp/sso-login-confirm`
4. A confirmation page is rendered that lists the raw SAML attributes that will be sent in the SAML response to the service provider in the next step
5. The confirmation page form is submitted with a button press to `/idp/sso-login-finish`
6. A SAML response is created and the browser is redirected back to the service provider (= eVaka apigw)

Notes:

- the SAML request uses the Redirect binding (= GET request with query parameters), and the SAML response uses the POST binding (= an HTML form that the browser submits automatically)
- the original SAML state (request, RelayState) is passed using hidden form inputs on every page so they persist until the final `/idp/sso-login-finish` request, which needs them
- the signature of the login request is not checked
- apigw checks the responses with the certificate `apigw/config/test-cert/dummy-idp.pem`, which must match the key `test-cert/dummy-idp.key`

## SAML logout flow

1. Service provider (= eVaka apigw) redirects the user's browser to `/idp/slo`.
2. The signature of the request is checked, and the IDP session is destroyed
3. A SAML response is created and the browser is redirected back to the service provider (= eVaka apigw)

Notes:

- IDP-initiated logout is not implemented
- the request and the response both use the Redirect binding

## Local development

Run `npm run dev` in the dummy-idp project directory.
