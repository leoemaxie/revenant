# Documentation

| Document | What it covers |
| --- | --- |
| [architecture.md](architecture.md) | Layers, modules, data flow, store format and storage keys |
| [detection.md](detection.md) | Every signal and rule, renames, conflict copies, the canary, thresholds and known gaps |
| [integration.md](integration.md) | Tests against real Syncthing devices and what Syncthing actually did |
| [releasing.md](releasing.md) | Cutting a release, Android signing, branch protection |
| [roadmap.md](roadmap.md) | The build plan, task by task, with a status line under each task |
| [adr/](adr) | Architecture decision records |
| [../apps/cli/README.md](../apps/cli/README.md) | The command line tool, its exit codes and its JSON |
| [../CHANGELOG.md](../CHANGELOG.md) | What changed in each release |

Decision records:

- [0001](adr/0001-zero-dependency-core.md): `core` has no dependencies.
- [0002](adr/0002-engine-never-touches-the-file-system.md): the engine never touches the file system.
- [0003](adr/0003-polling-instead-of-file-watchers.md): poll the vault instead of using file watchers.
- [0004](adr/0004-encryption-at-rest.md): encrypt stored history at rest.
