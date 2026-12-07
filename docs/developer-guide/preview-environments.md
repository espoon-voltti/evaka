<!--
SPDX-FileCopyrightText: 2017-2026 City of Espoo

SPDX-License-Identifier: LGPL-2.1-or-later
-->

# Preview Environments

A pull request can get an environment of its own that runs its code with Espoo's customizations, dev data and dev
login, at `https://pr-<number>.prevaka.espoon-voltti.fi`. Use one to show a change to testers or product owners
before it is merged. The environments are run by Espoo (infrastructure in the private evaka-infra repository,
`terraform/evaka-preview`).

## Starting one

1. Open the pull request from a branch in this repository. Pull requests from forks and Dependabot's pull requests
   cannot get a preview.
2. Add the label `preview` (needs triage access or more to the repository).
3. The **Preview** workflow waits for the pull request's **Build** workflow to copy the images, then starts the
   environment. The pull request shows a "View deployment" link, and Slack channel `#evaka-preview` announces the
   start and, a few minutes later, that it is ready.

Every push to the pull request redeploys it and keeps its data. To start over from the dev data, remove the label
and add it again.

## Using it

- Employee login is the dev login page; citizen login goes through the dummy Suomi.fi IdP, as in local development.
- No integrations: Suomi.fi messages, Koski and email are off, VTJ and Varda are mocks, and the environment cannot
  reach anything outside itself.
- Postgres, Valkey and the S3 mock run master's versions, so changes a pull request makes in `compose/` (such as
  `compose/db`) do not show in its preview.

## Removing it

- Remove the label or close the pull request.
- Everything is removed at 20:00 Helsinki time, and again at 04:00 for anything started in the evening. To continue
  the next day, push to the pull request or remove the label and add it again.

## When it does not start

- At most 5 previews run at once. The Preview check fails and Slack says which pull requests hold them.
- Images are kept for about a week. For an older pull request, re-run its Build workflow (or push) before adding the
  label.
- If the pull request changes a migration its preview's database has already run (edits or renumbers it, for example
  after a rebase), the service cannot start and Slack says so. Remove the label and add it again to start over from
  the dev data.
- GitHub runs no workflows for a pull request with merge conflicts, so neither labelling nor unlabelling one does
  anything until the conflicts are resolved.
- Errors in the Preview check name only the error type, because this repository's logs are public. `#evaka-preview`
  has the details; for container logs, ask Espoo's eVaka team.
