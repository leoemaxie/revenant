See [CHANGELOG.md](https://github.com/leoemaxie/revenant/blob/main/CHANGELOG.md) for what changed.

## Installers are unsigned

Code signing on Windows and notarisation on macOS need paid certificates, so these installers are
not signed. Your system warns you before opening them.

- **Windows:** when SmartScreen says it protected your PC, choose "More info", then "Run anyway".
- **macOS:** open the DMG, drag Revenant to Applications, then right click Revenant and choose
  "Open". Confirm once; later starts open normally.
- **Linux:** install the DEB with `sudo apt install ./revenant_*.deb`.
- **Android:** the APK is signed with the project's release key when the signing secrets are set.
  Allow installs from your browser or file manager when Android asks.

The command line tool is the `revenant-*.zip`; unzip it and run `bin/revenant`. It needs Java 21.
