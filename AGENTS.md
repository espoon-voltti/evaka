<!--
SPDX-FileCopyrightText: 2017-2026 City of Espoo

SPDX-License-Identifier: LGPL-2.1-or-later
-->

# Project Rules

## Comment Policy

**Unacceptable Comments**:

- Comments that repeat what code does
- Commented-out code (delete it)
- Obvious comments ("increment counter")
- Comments instead of good naming
- Comments about updates to old code ("<- now supports xyz")
- Comments responding to the current user prompt or task (tell the user instead)

**Commenting Principle**:

- Code should be self-documenting.
- Needing comments about what it does are a sign to refactor the code to be clearer.
- When making changes, existing comments should not be removed unless the change makes them invalid.
- Comments that document intent in tests are useful because it's often hard to see from test data initialisation what case is being tested.

**Comment Placement**:

- A doc comment tells the caller what the function or type does: its inputs, its result, and what it guarantees. A sentence goes there only if it stays true when someone writes the body again with a different algorithm.
- A note about one step, branch, field or special case goes at that line, branch or field, where someone about to change it will see it. Examples: why steps run in this order, why a branch ignores a value, why a field can be null, the source of an external rule.
- When a note fits in both places, put it at the line.

## Development Environment

The developer keeps the development environment running. Do not start, stop or restart its services. You can run integration tests and E2E tests without starting anything. If a test fails because a service cannot be reached, tell the user instead of starting the service.

## Database Schema

When you need to know the database structure (tables, columns, types,
constraints, indexes), read `docs/db/schema.sql`. It is the authoritative,
up-to-date snapshot of the full schema. Do NOT reconstruct structure by
reading the migration files under `service/**/db/migration/` — they are
incremental and require replaying history to understand the current
state.

## Developer Guide

`docs/developer-guide/` describes eVaka's own frameworks and conventions. Before you start, read `docs/developer-guide/index.md`, then the guides it lists for the area you work in. Before you change a feature, check whether it has a document under `docs/developer-guide/features/`.

## Checks

- **Frontend** (`frontend/`) and **API gateway** (`apigw/`): run the commands in that directory. In a new git worktree, run `yarn install` first. Never run `tsc`, `npx tsc` or `node_modules/.bin/tsc` directly; use the yarn scripts. After a change, run `yarn type-check` and `yarn lint:fix`, and fix the errors that your change caused.
- **Service** (`service/`): after a change, run `./gradlew assemble` and `./gradlew ktfmtFormat`, and fix the errors that your change caused.
- **Integration tests** share one database. Run one integration test command at a time, never several in parallel.
