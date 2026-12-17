<!--
SPDX-FileCopyrightText: 2017-2026 City of Espoo

SPDX-License-Identifier: LGPL-2.1-or-later
-->

# eVaka Review Guide

This guide tells a code reviewer what is easy to miss in eVaka, and which documents of the developer guide to read. The `thorough-code-review` skill in evaka-tools gives each reviewer the All Aspects section and the section of its own aspect. The section names are the skill's aspect names, so keep them as they are.

## All Aspects

- Read `docs/developer-guide/design-philosophy.md` before you review. It states eVaka's design principles, its testing philosophy, where code of each kind lives, and when eVaka optimizes.

## Correctness & Intent

- Date ranges are inclusive at both ends, and SQL writes them as `daterange(x, y, '[]')`. When the diff works with dates or date ranges, read `docs/developer-guide/date-time-utilities.md` and `docs/developer-guide/range-based-collections.md`.
- An async job can run more than once, so its handler must be idempotent. One job sends at most one email. When the diff plans or handles an `AsyncJob`, read `docs/developer-guide/service/async-jobs.md`.
- Municipalities configure eVaka differently, through `FeatureConfig` in the service and `frontend/src/lib-customizations/` in the frontend. A change can be right for one municipality and wrong for another. Migrations are shared by all municipalities, so they must not insert municipality-specific data. Default texts must not name a municipality or give its details. When the diff changes them, read `docs/developer-guide/frontend/customizations.md`.
- When the diff changes a feature that has a document in `docs/developer-guide/features/`, read that document. List the directory to find out.

## Tests & Verification

- Every query the change adds or changes needs integration test coverage, because SQL has no type safety.
- When the diff changes code or tests in `service/`, read `docs/developer-guide/service/testing.md`.
- When the diff changes an E2E spec in `frontend/src/e2e-test/`, read `docs/developer-guide/frontend/e2e-testing.md`.

## Security & Safety

- Every endpoint authorizes before it does anything else, with `accessControl.requirePermissionFor` and an `Action`. Check that the rules of that action in `Action.kt` allow no more than the endpoint does. A query that lists resources filters them with `requireAuthorizationFilter`.
- Citizen endpoints (`*ControllerCitizen.kt`, paths under `/citizen`) are open to every logged-in citizen. A citizen must reach only the data that the action's rules grant.
- Every successful request writes an audit event with the IDs that `docs/developer-guide/service/logging.md` asks for.
- SQL takes values only through `${bind(...)}`, never by concatenation.
- When the diff adds or changes an endpoint, an `Action` or its rules, or a query that an endpoint calls directly or through other functions, read `docs/developer-guide/service/acl.md`.
- When the diff adds or changes an endpoint or an audit event, read `docs/developer-guide/service/logging.md`.

## Quality & Conventions

- When the diff changes files in `frontend/`, read the guides in `docs/developer-guide/frontend/`.
- When the diff adds or changes SQL in a `sql(...)` block, read `docs/developer-guide/service/database.md`.
- When the diff adds a migration under `service/src/main/resources/db/migration/`, read `docs/developer-guide/service/migrations.md`.
- Time comes from the `EvakaClock` that the code is given (`clock.now()`, `clock.today()`). A static `now()` ignores `MockEvakaClock` in tests.

## Performance & Resource Usage

- A query function called inside a loop over rows runs one query per row.
- When the diff adds or changes SQL in a `sql(...)` block, read `docs/developer-guide/service/database.md`.
- A migration runs against the production data of every municipality. When the diff adds a migration under `service/src/main/resources/db/migration/`, read `docs/developer-guide/service/migrations.md` and check the migration against its index conventions.
