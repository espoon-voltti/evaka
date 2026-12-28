// SPDX-FileCopyrightText: 2017-2020 City of Espoo
//
// SPDX-License-Identifier: LGPL-2.1-or-later

import { once } from 'node:events'
import type { AddressInfo } from 'node:net'

import express from 'express'
import pino from 'pino'
import { describe, expect, it, test } from 'vitest'

import { createSha256Hash } from '../crypto.ts'
import {
  contentLengthResSerializer,
  createLoggingMiddleware,
  queryStringReqSerializer,
  reqSerializer,
  resSerializer,
  userIdHashReqSerializer
} from '../logging.ts'
import tracing from '../middleware/tracing.ts'
import type { PinoRequest, PinoResponse, UserPinoRequest } from '../types.d.ts'

const path = '/api/grants/youth/v1/grant-applications'
const queryString =
  'associationId=3cfe8152-4e84-48ab-ae13-15bcfa9b69b7&periodId=a506303b-31e5-42c9-8ce0-7574d383c2a6'

const validPinoReq: PinoRequest = {
  url: `${path}?${queryString}`,
  params: {},
  query: {}
}

const validPinoRes: PinoResponse = {
  headers: {
    'content-length': '123'
  }
}

describe('logging', () => {
  describe('userIdHashReqSerializer', () => {
    it('adds userIdHash to request when request has User', () => {
      const USER_ID = 'abc123'
      const MOCK_REQ: UserPinoRequest = {
        url: 'http://localhost',
        path: '/',
        params: {},
        query: {},
        raw: {
          user: {
            id: `${USER_ID}`,
            roles: []
          }
        }
      }

      const output = userIdHashReqSerializer(MOCK_REQ)

      expect(output).toHaveProperty('userIdHash')
      expect(output.userIdHash).toEqual(createSha256Hash(USER_ID))
    })
  })

  it('adds an empty string as userIdHash when request has no User', () => {
    const MOCK_REQ: UserPinoRequest = {
      url: 'http://localhost',
      path: '/',
      params: {},
      query: {},
      raw: {}
    }

    const output = userIdHashReqSerializer(MOCK_REQ)

    expect(output).toHaveProperty('userIdHash')
    expect(output.userIdHash).toEqual('')
  })

  it('adds an empty string as userIdHash when request User has null ID', () => {
    const MOCK_REQ: UserPinoRequest = {
      url: 'http://localhost',
      path: '/',
      params: {},
      query: {},
      raw: {
        user: {
          id: null,
          roles: []
        }
      }
    }

    const output = userIdHashReqSerializer(MOCK_REQ)

    expect(output).toHaveProperty('userIdHash')
    expect(output.userIdHash).toEqual('')
  })

  describe('queryStringReqSerializer', () => {
    describe('given a request with a query string', () => {
      test('returns a serialized request with a path and queryString fields', () => {
        const serializedReq = queryStringReqSerializer(validPinoReq)
        expect(serializedReq.path).toEqual(path)
        expect(serializedReq.queryString).toEqual(`?${queryString}`)
      })
    })

    describe('given a request without a query string', () => {
      test('returns a serialized request with a path field a an empty queryString field', () => {
        const reqWithoutQueryString: PinoRequest = {
          url: path,
          params: {},
          query: {}
        }
        const serializedReq = queryStringReqSerializer(reqWithoutQueryString)
        expect(serializedReq.path).toEqual(path)
        expect(serializedReq.queryString).toEqual('')
      })
    })
  })

  describe('contentLengthResSerializer', () => {
    describe('given a response with a content length', () => {
      test('returns a serialized response with content length returned as is', () => {
        const serializedRes = contentLengthResSerializer(validPinoRes)
        expect(serializedRes.contentLength).toEqual(
          Number(validPinoRes.headers['content-length'])
        )
      })
    })

    describe('given a response without a content length', () => {
      test('returns a serialized response with content length set to -1', () => {
        const resWithoutContentLength: PinoResponse = {
          headers: {}
        }
        const serializedRes = contentLengthResSerializer(
          resWithoutContentLength
        )
        expect(serializedRes.contentLength).toEqual(-1)
      })
    })
  })

  describe('reqSerializer', () => {
    describe('given one serializer', () => {
      test('returns a correctly serialized request', () => {
        const serializedReq = reqSerializer([queryStringReqSerializer])(
          validPinoReq
        )
        expect(serializedReq.path).toEqual(path)
        expect(serializedReq.queryString).toEqual(`?${queryString}`)
      })
    })
  })

  describe('resSerializer', () => {
    describe('given one serializer', () => {
      test('returns a correctly serialized response', () => {
        const serializedRes = resSerializer([contentLengthResSerializer])(
          validPinoRes
        )
        expect(serializedRes.contentLength).toEqual(
          Number(validPinoRes.headers['content-length'])
        )
      })
    })
  })

  describe('createLoggingMiddleware', () => {
    test('logs the request without credentials from request and response headers', async () => {
      // An app which captures its access log line and sets a cookie in the response
      const logLine = Promise.withResolvers<string>()
      const app = express()
      app.use(tracing)
      app.use(
        createLoggingMiddleware(
          pino({ messageKey: 'message' }, { write: logLine.resolve })
        )
      )
      app.get('/test', (_, res) => {
        res.cookie('session', 'secret-set-cookie').json({ ok: true })
      })
      const server = app.listen(0)
      try {
        // A request with credentials in its headers
        await once(server, 'listening')
        const { port } = server.address() as AddressInfo
        await fetch(`http://localhost:${port}/test?a=1`, {
          headers: {
            authorization: 'Basic secret-authorization',
            cookie: 'session=secret-cookie',
            'x-request-id': 'test-trace-id'
          }
        })

        // No credentials in the log line, which still identifies the request and response
        const line = await logLine.promise
        expect(line).not.toContain('secret')
        const { req, res, responseTime } = JSON.parse(line) as {
          req: Record<string, unknown>
          res: Record<string, unknown>
          responseTime: unknown
        }
        expect(req).not.toHaveProperty('headers')
        expect(res).not.toHaveProperty('headers')
        expect(req).toMatchObject({
          method: 'GET',
          path: '/test',
          queryString: '?a=1',
          traceId: 'test-trace-id'
        })
        expect(req.remoteAddress).toEqual(expect.any(String))
        expect(res).toMatchObject({ statusCode: 200, contentLength: 11 })
        expect(responseTime).toEqual(expect.any(Number))
      } finally {
        server.close()
      }
    })
  })
})
