# Contributing

1. Open an issue describing the failure you saw, with the sync tool involved if you know it.
2. Branch from `main`. Keep changes small and focused.
3. Run `./gradlew ktlintCheck :core:jvmTest :presentation:jvmTest :ui:desktopTest :adapters:jvm-files:test :apps:desktop:test :apps:cli:test`
   before pushing.
4. Add a scenario to `core/.../simulation/Scenario.kt` when you fix a loss pattern the existing
   scenarios do not cover. Scenarios run in tests and in the Playground. If a real sync tool behaves
   differently from what Revenant expects, add a scenario to `integration/syncthing/run.sh` and
   record what happened in `docs/integration.md`.
5. Describe in the pull request what you ran and what you could not run.
6. Add a line to `CHANGELOG.md` under `[Unreleased]` for anything a user would notice.

Read `AGENTS.md` for architecture rules. Use clear commit messages in the imperative mood.
