# Dependency advisories, December 2026

Checked on 27 December 2026 with `cargo deny check`. All versions listed as affected were already on `main`.

Nothing here is an independent audit. "Exposure" is our own reading of how Ember uses each library.

## Summary

| Library | Affected version | Advisory | Can it be triggered in Ember today? | Recommended | Where the change is |
|---|---|---|---|---|---|
| `serde_json` | 1.0.154 | RUSTSEC-2026-0649, 0650, 0659 | Not found. The affected types are not used | 1.0.157 | Done on `claude/ember-v1` |
| `url` | 2.5.8 | RUSTSEC-2026-0592 | Not found. Ember never calls `Url::origin()` | 2.5.9 | `claude/security-deps`, first commit |
| `snow` | 0.10.0 | RUSTSEC-2026-0626 | No, for the two reasons below | 0.10.2 | `claude/security-deps`, second commit |
| `dryoc` | 2.0.0 | RUSTSEC-2026-0602 | No. Ember does not use signatures | 2.0.1 | `claude/security-deps`, second commit |
| `curve25519-dalek` | 4.1.3 and 5.0.0 | RUSTSEC-2026-0620 | No with our builds | 5.1.1 | `claude/security-deps`, second commit |

The branch also replaces withdrawn ("yanked") releases of `serde`, `serde_core`, `serde_derive` and `pin-project-lite`.

## Exposure in detail

### snow: a failed handshake does not restore the cipher state

An attacker who can alter handshake messages could block a session, and in some handshake patterns learn an encrypted public key, if the program keeps using the same handshake after an error.

- Ember uses `snow` only for 1:1 chat, which is hidden for launch. File and message transfers do not use it. The CLI still has chat.
- `HandshakeInitiator::complete` takes the handshake by value and drops it on any error, so there is no second attempt on the same state (`core/src/thread/handshake.rs`).
- The pattern is `Noise_NNpsk2`, which sends no long-term public keys, so there is none to disclose.

If Ember later retries a handshake after an error, this conclusion no longer holds.

### dryoc: inconsistent Ed25519 key pairs are accepted

This concerns signing keys loaded from storage. Ember uses `dryoc` for encryption, key derivation, passphrases, hashing, sealed reports and random numbers. No signing function is called.

### curve25519-dalek: wrong results with AVX-512

- 4.1.3 is affected only when built with a nightly compiler. 5.0.0 is affected only when built with AVX-512 switched on, for example with `-C target-cpu=native` on such a machine.
- Ember builds with stable Rust and sets neither option. Android phones have no AVX-512.
- The advisory also says that the multiplication used for X25519 key exchange is not affected.

Until the update is merged: do not build the relay with `target-cpu=native`.

### url: stack overflow in `Url::origin()`

A crafted address can crash a program that calls this function. `reqwest` and `tower-http` bring the library in. No Ember code calls the function. We did not trace every call inside those two libraries.

## Compatibility of the cryptographic update

What was checked, on the second commit of `claude/security-deps`:

- All 160 Rust tests pass, including the shared test vectors for the drop format and the chat handshake.
- The current and the updated CLI open each other's transfers in both directions, with and without a passphrase (3 MB file, local relay).
- The Android library builds for arm64. It was not run on a phone with this update.
- `cargo deny check` passes completely.

What a reviewer should look at:

- The version numbers are small steps, but `snow` 0.10.2 moves to new major versions of the ciphers below it: `chacha20poly1305` 0.10 to 0.11, `blake2` 0.10 to 0.11, `aes-gcm` 0.10 to 0.11, `poly1305` 0.8 to 0.9. It also stops using `ring`.
- Both copies of `curve25519-dalek` become one, 5.1.1.
- Random numbers for `snow` now come from `getrandom` 0.4 instead of an older version.
- `snow` 0.10.2 needs Rust 1.87 and `dryoc` 2.0.1 needs Rust 1.89.
- `Cargo.lock` lists about 25 new packages, such as `p256`. They belong to options that Ember does not switch on, and they are not compiled.

## Recommendation

1. Merge the first commit. It contains no cryptography.
2. Have the second commit reviewed, then merge it before launch. There is no known way to exploit the current versions in Ember, so this does not need to be rushed past review.
3. Run `cargo deny check` on a schedule. New advisories appear without any change on our side.
