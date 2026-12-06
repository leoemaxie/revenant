# Releasing

Steps for the maintainer. A release builds desktop installers on Windows, macOS and Linux, the CLI
zip and the Android APK, and opens a draft GitHub Release with all of them attached.

## Cut a release

1. Move the entries under `[Unreleased]` in `CHANGELOG.md` to a new version heading with today's
   date, and merge that change.
2. Tag the merge commit and push the tag:

   ```bash
   git tag -s v1.2.3 -m "Revenant 1.2.3"
   git push origin v1.2.3
   ```

3. The `Release` workflow runs the tests, builds everything with `-PappVersion=1.2.3`, and creates
   a draft release named after the tag.
4. Open the draft, check the attached files and notes, then publish it.

Versions are `MAJOR.MINOR.PATCH`. A suffix such as `1.2.3-beta.1` is allowed in the tag; the MSI
installer drops the suffix because it only accepts numbers, and the Android version code is
`MAJOR * 10000 + MINOR * 100 + PATCH`.

## Android signing

The release build signs the APK only when these repository secrets are set. Without them it builds
an unsigned APK, and local builds keep working.

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | The keystore file, Base64 encoded |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore password |
| `ANDROID_KEY_ALIAS` | The key alias |
| `ANDROID_KEY_PASSWORD` | The key password |

Create the keystore once and keep it, with its passwords, somewhere safe outside the repository.
Losing it means existing installs cannot update.

```bash
keytool -genkeypair -v -keystore revenant-release.jks -alias revenant \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 revenant-release.jks   # paste into ANDROID_KEYSTORE_BASE64
```

Never commit the keystore. `.gitignore` ignores `*.jks` and `*.keystore` as a safety net.

To build a signed release locally, set the same values as environment variables:

```bash
export REVENANT_KEYSTORE_PATH=/path/to/revenant-release.jks
export REVENANT_KEYSTORE_PASSWORD=...
export REVENANT_KEY_ALIAS=revenant
export REVENANT_KEY_PASSWORD=...
./gradlew :apps:android:assembleRelease -PappVersion=1.2.3
```

**Not quantum safe.** Android's APK signature schemes accept only RSA, ECDSA and DSA keys, none of
which are safe against a future quantum computer. There is no post quantum option in the Android
signing schemes yet. Use the largest RSA key the tools allow, as above, and move to a post quantum
scheme when Android offers one. This affects who can publish updates, not the privacy of the
history, which uses AES-256 (see `docs/adr/0004-encryption-at-rest.md`).

## Desktop signing

Windows code signing and macOS notarisation need paid certificates, so installers are unsigned for
now. `.github/release-notes.md` tells users how to open them. When certificates are available, add
the signing steps to the `desktop` job in `.github/workflows/release.yml`.

## Branch protection

An agent cannot change repository settings. In GitHub, under Settings, Branches, add a rule for
`main`: require a pull request before merging, require the `CI / check` status to pass, and block
force pushes.
