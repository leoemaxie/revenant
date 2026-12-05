# 0002. The engine never touches the file system

Status: accepted

## Context

Sync tools write files at unpredictable times. Reading and writing inside the engine would tie it
to one platform and make races hard to test.

## Decision

Platforms pass `ObservedFile` values and the current time into `RevenantEngine.scan`. The engine
returns plans, and platform code applies them. The controller registers each expected write before
performing it so the next scan does not flag Revenant's own restore.

## Consequences

The engine is deterministic and fully testable with the sync simulator. The controller carries the
concurrency rules, and `VaultControllerTest` covers them.
