# Changelog

All notable changes to Revenant are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). Update this file in every release pull
request.

## [Unreleased]

## [0.1.0] - 2026-12-07

### Added

- Sync conflict copies from Syncthing, Dropbox, Nextcloud, ownCloud and Obsidian Sync are found,
  and OneDrive, iCloud Drive and Google Drive copies when they resemble their original. Merge into
  the original, keep the original, or keep the copy.
- An optional canary file per device that reveals a sync tool serving old data, with the notes to
  check first.
- Renames and moves are recognised instead of reported as vanished notes, and text moved to another
  note is not reported as lost.
- Near matches with older versions, reopened Markdown tasks, lost headings and front matter dates
  that go backwards count as evidence.
- Bring back only some lost blocks with "Choose blocks".
- Dismiss with a reason, stop watching a file, and undo a dismissal.
- Settings, saved per folder: scan interval, notifications, watched extensions and folders,
  ignored files, Markdown signals, history size, canary and device name.
- A timeline of every stored version of a note, with restore of any version.
- A health page with counts, patterns by weekday and time of day, false alarm rates and devices.
- A first run walkthrough that plays a real overwrite on simulated devices.
- Desktop: tray icon, keeps watching with the window closed, notifications, one instance per user,
  start at login for installed apps, and optional passphrase protection of the history.
- Android: background scans about every 15 minutes, notifications, and history encrypted with an
  Android Keystore key.
- The `revenant` command line tool with JSON output.
- Keyboard shortcuts with a help overlay, line marks that do not rely on colour, and content
  descriptions for screen readers.

### Changed

- The interface uses Material 3. On Android it follows the system colors, with one top bar and back arrow,
  a bottom navigation bar and pull to refresh. The desktop layout stays compact.
- History is saved as an index and one file per note, so a save only rewrites what changed. Older
  single snapshots are migrated on first start and kept as a backup.
- Store format version 2. Version 1 snapshots are still read.
- Unchanged files are skipped by size and modified time between full reads.
- Android writes are read back and checked, and written once more when they did not stick.
- Light theme accents are darker so every text colour meets 4.5:1 contrast.

### Fixed

- A restore written just before the app closed was reported as an overwrite after the restart.
