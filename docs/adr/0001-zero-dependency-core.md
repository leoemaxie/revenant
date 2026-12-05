# 0001. A zero dependency common core

Status: accepted

## Context

The detection logic must behave identically on Android, desktop and the browser, and must be easy
to test without devices. Libraries for hashing, diffing and file access differ per platform.

## Decision

`core` uses only the Kotlin standard library. SHA-256, diff, merge and the store format are written
in common Kotlin. File and clock access are supplied by platform code.

## Consequences

Every target runs the same tested code, which maximises shared code and keeps tests fast. We own
the correctness of the hash and diff, so both have reference tests. Large files are slower than
with native libraries, so files over 1 MiB are skipped.
