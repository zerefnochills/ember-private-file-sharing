# Ember Receive protocol, draft 1

- **Status:** draft for outside review. **Not implemented.** No released or debug build of Ember contains it.
- **Date:** 28 December 2026
- **Reads with:** [the Phase 2C design](phase-2c-receive.md) (why), [the review package](../reviews/receive-review-package.md) (what to check), protocol spec v1 (drops)
- **Example values:** [`receive-vectors/receive-draft-1.json`](receive-vectors/receive-draft-1.json)

MUST, MUST NOT and SHOULD are used as in RFC 2119. Each section is marked:

| Mark | Meaning |
|---|---|
| **[EXISTS]** | In Ember today, with tests |
| **[PROPOSED]** | Described here only |
| **[ASSUMED]** | Relied on, and not yet confirmed by anyone outside. Numbers refer to the list of assumptions in the review package |

---

## 1. Building blocks

| Part | Mark | Source |
|---|---|---|
| Drop encryption, K, padding, parts, bundles | [EXISTS] | Protocol spec v1, sections 2 to 6. Used unchanged |
| Upload, claim, finish, cancel, expiry, receipts, proof of work | [EXISTS] | Protocol spec v1, section 7, and ADR 0010 |
| Noise with X25519, ChaCha20-Poly1305 and BLAKE2s, library `snow` | [EXISTS] for chat, pattern `NNpsk2` | ADR 0008 |
| The pattern `Noise_NKpsk0_25519_ChaChaPoly_BLAKE2s` for Receive | [PROPOSED] | Section 4 |
| Keyed BLAKE2b (`crypto_generichash`) and `crypto_kdf_derive_from_key` | [EXISTS] in the libraries | libsodium definitions |
| Commitment, match code, key delivery | [PROPOSED] | Sections 5 to 7 |

Numbers of more than one byte are big-endian. `‖` joins bytes. `B(m)` is BLAKE2b with 32 bytes of output. `B[k](m)` is the same, keyed with `k`. Text in quotes is ASCII without an end byte. base64url is without padding.

---

## 2. Request [PROPOSED]

### 2.1 Values the receiver makes

| Name | Size | How |
|---|---|---|
| `rs`, `RS` | 32, 32 | New X25519 key pair for every request |
| `J` | 16 | Random. The "QR key" |
| `owner_token` | 32 | Random |
| `join_token` | 32 | `B[J]("ember-join-v1")` |
| `psk` | 32 | `B[J]("ember-psk-v1")` |

The relay gets `SHA-256` fingerprints of the base64url text of `owner_token` and `join_token`, as it does for delete tokens today. It MUST NOT get `J`, `RS`, `rs`, `psk`, the label or the accepted kinds.

`RS` is not sensitive. It is still left out, because the relay has no use for it.

### 2.2 Link

```
https://<host>/r/<requestId>#<payload>
```

`requestId` is 16 random bytes from the relay. `payload` in base64url:

| Offset | Size | Field | Rule |
|---|---|---|---|
| 0 | 1 | version | `0x01`. Others: refuse, "Update Ember" |
| 1 | 1 | flags | `0x00`. Others: refuse |
| 2 | 32 | `RS` | Section 4.3 |
| 34 | 16 | `J` | |
| 50 | 1 | accepts | bit 0 pictures, 1 PDF, 2 text files, 3 other. Bits 4 to 7 are `0`. At least one bit is set |
| 51 | 1 | longest time limit, hours | 1 to 12 |
| 52 | 1 | label length `n` | 0 to 80 |
| 53 | n | label | UTF-8, one line. Control characters and direction marks are refused. Nothing may follow |

The label is shown as the asker's words. It MUST NOT be turned into a link, styled, or used as a file name.

### 2.3 Two different times

| | Request window | Transfer time limit |
|---|---|---|
| Question it answers | Until when can someone **start sending**? | Until when can the files **be opened**? |
| Chosen by | Receiver, 15 minutes to 12 hours, 1 hour by default | **Sender**, up to the longest limit in the link |
| Kept by the relay as | `expires_at` of the request | `expires_at` of the drop |
| When it ends | No new sessions. Open comparisons stop. **Accepted transfers go on** | The relay deletes the drop. The request is not affected |

A client MUST show both with different words (section 10) and MUST NOT derive one from the other.

---

## 3. Session [PROPOSED]

A session is the short conversation between one sender and the receiver. Every message is exactly **1,024 bytes**: `0x01` (version) followed by 1,023 bytes of Noise data. The relay refuses any other length.

Inside the encryption, every message has the same form:

```
type (1) ‖ body length (2) ‖ body ‖ zero bytes up to the full size
```

The full size is 975 bytes for messages 1 and 2, and 1,007 for the others. A receiver of a message MUST check the type, the exact body length and that all padding is zero, and MUST end the session otherwise.

| Type | From | Body | Body size |
|---|---|---|---|
| 1 | sender | empty | 0 |
| 2 | receiver | `C`, the commitment | 32 |
| 3 | sender | `Ns` ‖ files (1) ‖ total bytes (8) ‖ kinds (1) | 42 |
| 4 | receiver | `Nr` | 32 |
| 5 | sender | decision (1) ‖ reason (1) | 2 |
| 6 | receiver | decision (1) ‖ reason (1) | 2 |
| 7 | sender | drop ID (16) ‖ K (32) ‖ expiry, Unix seconds (8) ‖ flags (1) | 57 |
| 8 | receiver | empty: "stored" | 0 |

- Decision: `1` yes, `0` stop. Reason: `0` none, `1` the codes differ, `2` time ran out, `3` cancelled, `4` not wanted. Reasons are for wording only and MUST NOT change what a client does.
- `Ns`, `Nr`: 32 random bytes each.
- Flags of message 7: bit 0 is "opens once". Others are `0`.
- Files: 1 to 20. Kinds use the bits of "accepts".

---

## 4. Handshake [PROPOSED]

### 4.1 Pattern

```
Noise_NKpsk0_25519_ChaChaPoly_BLAKE2s
  <- s                    RS, from the link
  -> psk, e, es           message 1
  <- e, ee                message 2
```

The sender is the initiator. The pre-shared key is `psk`. The prologue is:

```
"ember-receive-v1" ‖ host length (1) ‖ host ‖ requestId (16) ‖ payload (all bytes of 2.2)
```

`host` is the host of the link in lower-case ASCII, with `:port` only when the link has one.

Messages 3 to 8 are Noise transport messages in order, with empty additional data. Each direction counts its own.

### 4.2 Why the QR key is mixed in

Someone who records the relay's traffic without having seen the link has to break the key exchange **and** guess 16 random bytes. Someone who has seen the link does not have this obstacle. **[ASSUMED A4]**

### 4.3 Keys that must be refused

A client MUST refuse `RS` and the other side's temporary key if they are one of the known X25519 values of low order, before any calculation with them. `snow` 0.10.0 does **not** do this: in a test it accepted an all-zero key. **[ASSUMED A6]**: refusing the published list is enough.

### 4.4 Errors

A Noise state that has returned an error MUST be dropped. It MUST NOT be tried again, not even with the same message (see the `snow` advisory in `docs/security/dependency-advisories-2026-12.md`).

---

## 5. Match code [PROPOSED]

```
C    = B("ember-commit-v1" ‖ sessionId (16) ‖ Nr)
D    = B("ember-match-v1" ‖ h ‖ Nr ‖ Ns)
code = (first 8 bytes of D as a number) mod 1,000,000, six digits with leading zeros
```

`h` is the Noise handshake hash after message 2. The code is shown as two groups of three.

### 5.1 Order

1. The receiver chooses `Nr` when it answers message 1, and sends `C` in message 2.
2. The sender checks message 2, then sends `Ns` in message 3.
3. The receiver calculates the code. Before it sends message 4, it MUST
   a. add one to the number of codes shown for this request, in storage that survives a restart, and
   b. show the code on its screen.
4. The sender checks that `Nr` fits `C`. If not, it stops and shows nothing.
5. The sender shows the code.

### 5.2 Limits that the odds depend on

| Rule | Value | Who |
|---|---|---|
| Message 2 is sent only while the request screen is visible | always | Receiver |
| Codes shown for one request | at most 60, then the request pauses for good | Receiver |
| Sessions between message 2 and an answer | at most 3 | Receiver |
| Two open sessions with the same code | the later one is stopped | Receiver |
| From message 1 being answered to message 4 | 60 seconds | Both |
| Time to answer | 2 minutes | Both |
| New session after a stop | only after the person taps again | Sender |

### 5.3 Claim to be reviewed **[ASSUMED A1, A2, A3]**

For a person in the middle who knows the link and controls the relay, and two people who compare honestly on unmodified clients: the chance that both see the same code in sessions that are not each other's is at most `s × r / 1,000,000`, where `s` is the number of sessions the sender starts and `r` the number of codes the receiver shows while they run, plus a negligible term. With one sender session and `r = 60` this is 0.006%.

Reasoning, not a proof:

- **Towards the sender,** the attacker sends `C` before it learns `Ns`. `Ns` is random, so the sender's code is decided after the attacker can no longer influence it.
- **Towards the receiver,** the attacker sends its `Ns` before it learns `Nr`, which `C` hides. When it learns the code, that code has already been counted and shown.
- The attacker can hold the sender's session at message 4 and use the 60 seconds for tries against the receiver. That is why `r` is in the formula and why step 3a comes before message 4.
- `h` covers the link, both temporary keys and both handshake messages. Equal codes with different `h` would need a collision or a lucky guess.

---

## 6. When K may leave [PROPOSED]

The sender's client sends message 7 only when **all** of these are true:

1. the handshake is complete, and `Nr` fits `C`
2. the code is on this screen
3. **this** person has pressed Yes, in this session, after the code was shown
4. message 6 has arrived with decision `1`
5. the drop has been created on the relay, and no part has been uploaded
6. no time limit has passed, and nobody has stopped

Message 6 comes from whoever is at the other end. It MUST NOT be shown or treated as proof of anything.

The first part is uploaded only after message 8. If message 8 does not arrive within 30 seconds, the sender deletes the drop and says that nothing was sent.

The receiver sends message 8 only after K, the drop ID and the expiry are in encrypted storage (section 8).

**Invariants for tests**

| # | Always true |
|---|---|
| I1 | No byte of K and no file part leaves the sender before condition 3 |
| I2 | A code is counted before `Nr` is sent, also when the app is stopped in between |
| I3 | No screen says "sent" before the relay has confirmed the completed upload |
| I4 | Doing nothing never leads to Yes |
| I5 | An error in any message ends the session, and the session cannot continue |
| I6 | A sender's client never learns another session's ID, code, size or number |
| I7 | Closing a request changes nothing about accepted drops |

---

## 7. After the session

Everything is an ordinary drop **[EXISTS]**: resumable upload, claim, finish, receipt, expiry, cancelling.

The receiver's phone shows "On its way" while the relay reports `uploading`, "Ready to open" for `available`, and "Never finished arriving" when the relay no longer has a drop that was never complete.

### 7.1 When cancelling works **[EXISTS]** on the relay since ADR 0010

| State | Cancelling | What may already be with the recipient |
|---|---|---|
| Uploading | Works | Nothing |
| Available | Works | With open once: nothing. Without it: copies of everyone who opened it. The sender cannot see this |
| Opening started | Works for what was not downloaded yet | Part or all. The receipt says so |
| Opening reported | **No longer possible.** The relay has already deleted it | Assume all |
| Expired, removed, lapsed | **No longer possible.** Nothing is left on the relay | Unknown |

No client may say or suggest that cancelling, expiry or deletion reaches a copy that someone saved.

### 7.2 Opening proof [PROPOSED], optional

```
P = crypto_kdf_derive_from_key(32, 4, "EMBERv1_", K)
```

The receiver's client sends `P` with `finish`. The relay stores it with the reason and returns it in the receipt. The sender compares. A match shows that whoever reported the opening had K. It does not show that a person read anything, or who it was. Sub-key number 4 is reserved in protocol spec v1 and unused. **[ASSUMED A7]**

A client that gets no `P`, or a wrong one, keeps today's wording, "Reported opened".

### 7.3 Management ticket

```
https://<host>/t/<dropId>#<payload>
```

| Offset | Size | Field |
|---|---|---|
| 0 | 1 | version `0x01` |
| 1 | 1 | flags. Bit 0: the opening check follows |
| 2 | 32 | the drop's delete token **[EXISTS]** |
| 34 | 32 | only with bit 0: `B("ember-opened-v1" ‖ P)` |

The ticket MUST NOT contain K, `P`, a file name or the label. It is offered only after the upload is complete, because the delete token also allows uploading until then.

---

## 8. Storage

| Where | What | Until |
|---|---|---|
| Receiver's phone [PROPOSED] | `rs`, `J`, `owner_token`, number of codes shown | The request closes |
| Receiver's phone [PROPOSED] | K, drop ID, expiry, open once, summary | Opened once, expired, or removed by the person |
| Receiver's phone | `Nr`, Noise states | Memory only, end of session |
| Sender's page [PROPOSED] | K, files | Memory only, until the upload ends |
| Sender's page [PROPOSED] | Ticket | The open tab. Elsewhere only if the person keeps it |
| Relay [PROPOSED] | Request record: ID, times, two fingerprints | The request closes |
| Relay [PROPOSED] | Sessions and their messages | Memory only, 10 minutes at most |

On Android, the stored values are encrypted with AES-GCM under a key that the Android Keystore made and does not give out, in a folder that is never backed up. **[ASSUMED A8]**

---

## 9. Relay [PROPOSED]

### 9.1 Endpoints

All answers have `Cache-Control: no-store`. Errors keep the form `{"error", "message"}`.

**`POST /v1/requests`**, proof of work

```json
{ "ttl_secs": 3600, "join_token_hash": "<base64url>", "owner_token_hash": "<base64url>", "pow": { "challenge": "…", "nonce": 1 } }
→ 201 { "id": "<22 characters>", "expires_at": 1800000000 }
```

**`POST /v1/requests/{id}/sessions`**, `Authorization: Bearer <join_token>`, proof of work

```json
{ "message": "<base64url, 1,024 bytes>", "pow": { … } }
→ 201 { "id": "<22 characters>", "token": "<base64url>", "expires_at": 1800000000 }
```

**`GET /v1/requests/{id}/events?after=<n>&wait=<0 to 25>`**, owner token

```json
→ 200 { "events": [ { "n": 7, "session": "<id>", "kind": "message", "seq": 3, "message": "<base64url>" },
                    { "n": 8, "session": "<id>", "kind": "ended" } ] }
```

**`GET /v1/sessions/{id}/messages?after=<seq>&wait=<0 to 25>`**, session token: messages for this sender, and `"receiver": "here" | "away"`.

**`POST /v1/sessions/{id}/messages`**, session or owner token: `{ "seq": 3, "message": "…" }`. The same `seq` with the same content answers `200` again. With other content it answers `409` and ends the session.

**`DELETE /v1/sessions/{id}`** (session or owner token) and **`DELETE /v1/requests/{id}`** (owner token): `204`.

### 9.2 Rules

- A request that is closed, expired, full or unknown answers a sender with `410` and the same body. The check of the join token MUST take the same path for all four.
- At most 10 sessions wait or run for one request. At most 16 messages in one session.
- Sessions have their own rate allowance, separate from uploads: [EXISTS] as a mechanism since ADR 0010.
- A sender's request never returns a count, a position or another session's ID.
- The relay MUST NOT store that a drop belongs to a request, and gets no field that says so.
- The access log uses route patterns only, as today.
- Takedown accepts `target_type: "request"`, and closes it.
- All request endpoints answer `404` unless the relay was started with `--enable-requests`. The option is off by default until gate G4.

---

## 10. Words

| Meaning | Receiver sees | Sender sees |
|---|---|---|
| Request window | "Takes files until 20:00" | "They take files until 20:00" |
| Transfer time limit | "You can open this until 01:55" | "They can open it until 01:55" |
| Both on one screen | "This request closes at 20:00. Files already sent keep their own time limit." | "You choose how long they can open your files. This does not depend on when the request closes." |
| After cancelling | "They cancelled it" if known, else "No longer available" | "You cancelled it. The relay reports it deleted. A copy they saved stays with them." |
| Too late | | "It can no longer be cancelled. A copy they saved stays with them." |

---

## 11. Versions

- The first byte of the link, the ticket and every message is a version. Unknown versions are refused with "Update Ember".
- Any change to a label in quotes, a size, an order or a pattern needs a new version.
- Old Ember versions do not know `/r/` and `/t/` links. They say that the link is not complete, and send nothing.

---

## 12. Example values

[`receive-draft-1.json`](receive-vectors/receive-draft-1.json) holds one complete session with fixed keys. It was calculated by [`generate.py`](receive-vectors/generate.py) from this text, and compared with the `snow` library: all eight messages, the handshake hash and the code (`270 646`) were the same. That shows the text is clear enough to implement twice. It says nothing about whether the design is secure.

Milestone C3 has to add: wrong commitment, wrong order, changed padding, low-order keys, wrong QR key, changed label, and the largest and smallest labels.
