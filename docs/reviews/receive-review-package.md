# Review package: Ember Receive and match code

- **For:** independent reviewers (cryptography, application security) and the owner
- **Date:** 28 December 2026
- **Status:** ready to send. **No reviewer has been chosen. No outside review of any part of Ember has taken place.**
- **Asked for:** an opinion on paper first (gate G2), then on code (gate G4)

---

## 1. Read in this order

| # | Document | Why |
|---|---|---|
| 1 | This page | What exists, what is proposed, what we assume |
| 2 | [`docs/design/receive-protocol-draft.md`](../design/receive-protocol-draft.md) | Every byte and rule |
| 3 | [`docs/design/phase-2c-receive.md`](../design/phase-2c-receive.md), sections 6, 7 and 12 | Reasons, threats, gates |
| 4 | [`docs/protocol-spec.md`](../protocol-spec.md), sections 2 to 8 | The drop format underneath |
| 5 | [`docs/threat-model.md`](../threat-model.md) | T1 to T19. T20 to T33 are in the design |
| 6 | [`docs/security/dependency-advisories-2026-12.md`](../security/dependency-advisories-2026-12.md) | Library updates waiting for review |

Example values: [`docs/design/receive-vectors/`](../design/receive-vectors/).

## 2. In one paragraph

A receiver shows a QR code with a public key and 16 random bytes. A sender opens it in a browser without an account. Both devices run a Noise handshake through an untrusted relay. The receiver commits to a random number, the sender reveals one, the receiver counts and shows a six-digit code and then reveals its own. Two people compare the codes. Only after the sender's own Yes does the sender's device hand over the key of an ordinary Ember drop.

---

## 3. What exists, what is proposed

### 3.1 Exists today

Working code with automated tests. **Not audited.**

| Part | Where | Tests |
|---|---|---|
| Drop encryption and format, bundles of files | `core/src/`, `web-receiver/crypto.js` | `testvectors/`, `core/tests/` |
| Relay for drops, receipts, cancelling, limits | `server/src/` | `server/tests/` |
| One reason for each ending, atomic with opening | `server/src/ending.rs`, ADR 0010 | `server/tests/ending_tests.rs` |
| Android app, browser page for opening, command line | `android/`, `web-receiver/`, `tools/cli/` | in each folder |
| Noise `NNpsk2` for chat. **Hidden**, not offered to people | `core/src/thread/` | `testvectors/thread-v1.json` |
| Page files with their own address and integrity values | `web-receiver/build.js` | `web-receiver/e2e/` |

### 3.2 Proposed, no product code

Requests, sessions, the `NKpsk0` handshake, commitment, match code, delivery of K, management ticket link, encrypted key storage on Android, sending from a browser, the Rust core in the browser, and the opening proof.

`Features.ASK_FOR_FILES` is `false` in every build. The screens for it exist only in the demo of debug builds, use sample files and send nothing. The relay has no request endpoints.

### 3.3 Tried outside the product

| What | Result | What it does not show |
|---|---|---|
| Handshake and messages with `snow` 0.10.0 and separately in Python | Same bytes, same code | Security |
| Handshake without the QR key, or with a changed link | Refused | |
| `snow` 0.10.0 with an all-zero public key | **Accepted.** The draft therefore requires a check | Whether the published list of bad keys is complete |
| Rust core and `snow` built for browsers | Builds, about 356 KB compressed | That it runs, its speed, or its random numbers |

---

## 4. Assumptions waiting for confirmation

Nobody outside has confirmed any of these. If one is wrong, the last column says what changes.

| # | We assume | Based on | Confirmed by | If wrong |
|---|---|---|---|---|
| A1 | Commit, reveal, reveal gives the attacker one try for each code shown | Known protocols of this kind (Vaudenay 2005, Pasini and Vaudenay 2006, Lindell 2009). We could read summaries, not the full papers | Cryptographer, G2 | New message order, or a published protocol unchanged |
| A2 | Binding the code to the Noise handshake hash is enough to tie it to the keys | Purpose of the handshake hash in the Noise specification | Cryptographer, G2 | Put keys and link into the code directly |
| A3 | Counting codes on the receiver's phone limits the attacker also with many sessions at once | Own reasoning, draft 5.3 | Cryptographer, G2 | One comparison at a time, or more digits |
| A4 | Mixing in 16 bytes from the QR code protects recorded traffic if X25519 is broken later | Purpose of pre-shared keys in Noise | Cryptographer, G2 | Remove the claim, or use 32 bytes and a larger QR code |
| A5 | `NKpsk0` is right, although message 1 can be replayed by the relay | A replay cannot get past message 3. It can only take a place in the queue | Cryptographer, G2 | Extra round |
| A6 | Refusing the published low-order keys is enough | Practice in other libraries | Cryptographer, G2 | Check the result of every key exchange, which needs a change in the library |
| A7 | Sub-key 4 of K can be shown to the relay without helping anyone against the content | Key derivation with separate numbers | Cryptographer, G2 | Leave the opening proof out |
| A8 | Android's Keystore protects the stored keys on ordinary phones | Android documentation | Application reviewer, G4 | Shorter storage, or none |
| A9 | WebAssembly in browsers gives good random numbers and no harmful timing differences | Browser random source. Not measured | Application reviewer, G4 | libsodium in the browser as today, with a separate review |
| A10 | People compare codes when asked | **Doubtful.** Studies on pairing report mistakes. We could not read the numbers | Test with people, G5 | Ask the sender to type the code |
| A11 | People notice a wrong web address | **Probably false.** Listed so that nobody relies on it | Test with people, G5 | Recommend the app more strongly |
| A12 | The relay may handle requests like drops under Indian law | Nothing yet | Lawyer, G6 | Unknown |

---

## 5. Questions

### For the cryptographer (V1 to V6, V9)

1. Does the order in draft 5.1 give the bound in 5.3? Please try the case with one waiting sender and many receiver sessions.
2. Is there a published protocol we should use unchanged instead?
3. Is `NKpsk0` with a commitment in message 2 sound? Is anything lost because message 1 has no forward secrecy? It carries nothing.
4. Does the prologue cover everything a person is shown?
5. Can K leave in any order of messages that breaks section 6?
6. Are six digits, 60 codes and two minutes reasonable together?
7. Is the check of public keys in 4.3 right and complete?
8. Are the updates of `snow` and `dryoc` on `claude/security-deps` acceptable? They bring new major versions of the ciphers below them.
9. Is the opening proof harmless? Does it say anything beyond "had K"?

### For the application reviewer (V7, V8, V10)

1. Storage of request keys and K on Android, including app updates, restarts and removal.
2. The sender's page: content policy, integrity values, memory, and what serving it from a separate host would gain.
3. Relay: isolation of sessions, equal answers, limits, long waiting requests, memory use under load.
4. The ticket link: browser history, sharing, and what a finder can do.
5. File names, declared kinds and pictures from strangers.

---

## 6. Known weaknesses

Please do not spend time finding these again. Tell us if we underestimate them.

- **A copy of the website on another address defeats the match code.** It can act as a genuine sender towards the receiver.
- **The relay's operator can change the page** that browser senders use, and could then read files before encryption.
- The relay can delay, drop and refuse, and can report endings falsely.
- "Reported opened" needs only the drop's ID, not K. Tried and confirmed.
- With open once switched off, the sender cannot see openings.
- Anyone who saw the QR code can fill the queue, or use up the 60 codes and so end the request.
- A recipient can always keep a copy.
- Someone watching the relay live can link a session to the drop created right after it.

---

## 7. Gates

Unchanged from section 12.3 of the design. Status on 28 December 2026:

| Gate | Needed before | Status |
|---|---|---|
| G1 Owner approves the design | Any 2C code | **Given** for the direction. Work after C2 waits for the owner's next review |
| G2 Reviewer agrees with V1 to V4 on paper | App and browser screens on top of the protocol | **Open.** No reviewer yet |
| G3 Library updates reviewed and merged | Any release that contains Receive | **Open** |
| G4 Full report, serious findings fixed | Receive in a release build | **Open** |
| G5 Test with people meets its targets | Receive in a release build | **Open** |
| G6 Legal answers | Public launch | **Open** |

## 8. What we ask for in return

- A written report: findings with severity, and an answer to each question in section 5, including "cannot say".
- For G2: agree, agree with changes, or do not build this.
- A second look after fixes.
- Permission to publish the report, or a summary that you approve.

## 9. Try it

```bash
git clone https://github.com/zerefnochills/ember-private-file-sharing.git
```

```bash
git checkout claude/ember-v1
```

```bash
cargo test --workspace --locked
```

```bash
python3 docs/design/receive-vectors/generate.py
```

The last command needs Python with the `cryptography` package. The library updates are on the branch `claude/security-deps`.
