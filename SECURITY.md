# Security policy

## Supported versions

Revenant is in early development. Only the latest commit on `main` receives fixes.

## Reporting a vulnerability

Please do not open a public issue for a security problem.

Report it privately through GitHub:
[Report a vulnerability](https://github.com/leoemaxie/revenant/security/advisories/new).

Include what you found, the steps to reproduce it, and the impact you expect. You can expect a first
reply within seven days.

## Scope

Revenant reads and writes files in a folder you choose. These are in scope:

- Writing outside the chosen folder.
- Overwriting or deleting a file without the user restoring or merging it.
- Reading files the user did not choose.
- Corruption of the local revision store.
