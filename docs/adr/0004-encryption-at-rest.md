# 0004. Encrypt stored history at rest

Status: accepted

## Context

Revenant keeps full copies of notes in its own storage: `~/.revenant` on desktop and app private
storage on Android. On Android that storage is sandboxed and backup is off, but a rooted device or
a forensic copy can still read it. On desktop any program running as the user can read the history,
just as it can read the notes themselves.

## Decision

- **Algorithm.** AES-256-GCM through `javax.crypto`, in platform code only. Cryptography is never
  implemented in `core` or `ui`. `ui` only frames it: `SealedSnapshotStorage` wraps any
  `SnapshotStorage` and calls a platform `SnapshotCipher`. The roadmap placed the decorator in each
  app module; it lives in `ui` instead because the framing is identical on both platforms and
  contains no cryptography, so duplicating it would only add risk.
- **Format.** `revenant-sealed 1\n` followed by Base64 of `nonce (12 bytes) || ciphertext || tag
  (16 bytes)`. Every save uses a fresh random nonce from `SecureRandom`. The storage key is the
  associated data, so a blob moved to another key fails to open.
- **Quantum safety.** AES with 256 bit keys is considered safe against known quantum attacks.
  Keys are never wrapped with RSA or elliptic curve keys, which are not quantum safe. If keys are
  ever exchanged between devices, use ML-KEM, in a hybrid with X25519 where compatibility requires
  it. Nothing in this decision exchanges keys.
- **Android key storage.** A non exportable AES-256 key in Android Keystore, created on first use.
  Encryption is on by default.
- **Desktop key storage.** A passphrase, turned on by the user in Settings. The key is derived with
  PBKDF2 with HMAC SHA-256 from the JDK, 600,000 iterations and a random 16 byte salt. The salt, the
  iteration count and a sealed check value live in `~/.revenant/sealed.properties`; the passphrase
  and the key are never written anywhere.
  - The OS key stores (Windows DPAPI, macOS Keychain, Linux Secret Service) were rejected for now
    because each needs native access or a new dependency, and Linux has no single store that is
    always present.
  - Encryption is off by default on desktop, because the notes it copies are already readable by
    the same user, and a passphrase prompt blocks starting at login unattended. Users who keep the
    history on a shared or backed up disk can turn it on.
- **Lost key.** If the Android key is gone, the history cannot be decrypted; it is reset with a
  message and rebuilt from the next scan. If the desktop passphrase is forgotten, the prompt at
  start offers "Reset history", which moves the encrypted files into a dated
  `sealed-backup-<time>` folder and starts afresh. The notes themselves are never affected.
- **Migration.** A value without the `revenant-sealed 1` header is read as plain text and sealed on
  its next save. Turning protection on seals every saved value at once; turning it off writes every
  value back in plain text.

## Consequences

Android history is protected by the hardware backed key store with no user action. Desktop history
is protected only when the user chooses a passphrase, and then Revenant asks for it at every start,
including a start at login. Encrypting adds a little work to each save; with split storage (T24)
only the changed blobs are sealed.
