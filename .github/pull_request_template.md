## What changed

<!-- Describe the change and why it is needed. Link the issue it closes. -->

Closes #

## How it was checked

- [ ] `./gradlew ktlintCheck`
- [ ] `./gradlew :core:jvmTest :presentation:jvmTest :ui:desktopTest :apps:desktop:test`
- [ ] Other (describe)

<!-- State anything you could not run, for example the Android build. -->

## Checklist

- [ ] Behaviour changes in `core` have a test in `core/src/commonTest`.
- [ ] Detection changes update `docs/detection.md`.
- [ ] No new dependency in `core`.
- [ ] Docs match the behaviour.
