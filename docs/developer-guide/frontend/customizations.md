<!--
SPDX-FileCopyrightText: 2017-2026 City of Espoo

SPDX-License-Identifier: LGPL-2.1-or-later
-->

# Customizations

Each municipality has a directory under `frontend/src/lib-customizations/`, such as `espoo/` or `tampere/`. Its texts are merged over the default texts in `lib-customizations/defaults/`, key by key. A JSX value or an array replaces the default value as a whole.

## Default texts

Default texts must not name a municipality or give its details. Espoo's own texts go in `espoo/`, like every other municipality's.

When a text needs the municipality's own details, use a placeholder:

- Write it in square brackets, in the file's language and in the case the sentence needs, such as `[kunnan nimi]`, `[kunnan]`, `[kommunens]` or `[municipality name]’s`.
- Put links and email addresses on the `kunta.placeholder`, `kommun.placeholder` or `municipality.placeholder` domain.
- Example values in input hints count too, such as unit names and street addresses.

`lib-customizations/placeholders.spec.ts` fails when a municipality shows a placeholder in one of its languages. When you add a placeholder, add the override to every municipality in the same change.
