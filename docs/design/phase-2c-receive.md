# Phase 2C design: Receive and the match code

- **Status:** proposal, waiting for the owner's review. Nothing in this document is built.
- **Date:** 28 December 2026
- **Builds on:** protocol spec v1, ADR 0008 (Noise), ADR 0009 (several files), threat model T1 to T19
- **Rule for this phase:** no new cryptography ships before the outside review in section 12

---

## 1. Summary

**The idea.** A file sent to a request is an ordinary Ember drop. What is new is only how its key travels. Today the sender shows a link. In Receive, the sender's device hands the same information to the receiver's phone through a short encrypted conversation, and only after both people have compared a code.

This keeps the drop format, padding, expiry, open once, cancelling, receipts and the 50 MB limit exactly as they are.

**Five things to know before approving**

1. **The match code does not stop a fake website.** If a swapped QR code opens a copy of Ember on another address, that copy can show the correct code. Only the web address, or using the Ember app, protects against this. Section 6.4 explains why.
2. **A browser sender trusts the relay's operator.** The relay supplies the page. A dishonest relay could supply a page that copies files before encrypting them. This is true of every encrypted website, and it matters more here because the page now handles files before they are encrypted.
3. **The code should have six digits, not the four in the demo.** An attacker who gets 60 tries has a 0.6% chance with four digits and 0.006% with six.
4. **A specialist must review the handshake and match code before release.** The parts are standard. The way they are combined is ours.
5. **"Opened" was an overstatement, and is already corrected.** I tested it: a drop can be reported as opened without its key and without downloading anything. The app now says "Reported opened". Section 10 has the details.

**Decisions I need from you are in section 14.**

### What was checked, and what was not

| Claim | How it is known |
|---|---|
| The proposed handshake works in the library Ember already uses, and rejects a sender who has not seen the QR code | Tried in a throwaway program outside the repository |
| Ember's Rust core and that library build for browsers, about 356 KB compressed including metadata removal | Built once. **Not yet run in a browser** |
| An opening can be reported without the key | Tried against a local relay |
| Odds of a forged match | Calculated, assuming the review confirms the design |
| Request link lengths and QR sizes | Calculated for a 26-character relay address, not tested with cameras |
| Security proofs for this kind of code comparison | Published research exists (section 6.6). I could confirm the papers and their main claims, but could not open the full texts. **The reviewer must confirm that they apply** |
| Browser behaviour on real phones | Not tested |

---

## 2. Scope

**In the first release**

- Ask for files from the Android app, with a QR code or a link
- Send from any modern phone browser, or from the Ember app, with no account and no number
- Several senders at once, none of whom can see the others
- The sender chooses the time limit and open once, and can cancel
- A match code for every transfer, with both people present or on a call

**Not in the first release**

| Left out | Why |
|---|---|
| Receiving while nobody is watching | It removes the comparison, which is the main protection |
| Printed or permanent QR codes | A printed code is easy to cover with another one, and requests last 12 hours at most |
| Text messages through a request | A text box invites scammers to ask for one-time codes and passwords. The demo says "Pictures, PDFs and text"; here that means text files |
| Receiving in a browser | A browser tab is a poor place to keep a request open |
| Transfers above 50 MB, Exchange, Rooms, Nearby | Decided earlier |

---

## 3. Architecture

### 3.1 The parts, and who trusts whom

```mermaid
flowchart TB
  subgraph RD["Receiver's phone: trusted by the receiver"]
    direction LR
    RQ["Request<br/>private key, QR key"] --> ST["Received list<br/>K kept encrypted"]
  end
  subgraph RL["Relay: never trusted with content"]
    direction LR
    RS["Requests and sessions<br/>sealed messages only"] ~~~ BL["Drops<br/>ciphertext only"] ~~~ WEB["Web page<br/>for browser senders"]
  end
  subgraph SD["Sender's device: trusted by the sender"]
    direction LR
    F["Original files"] --> PR["Cover, Stamp,<br/>clean, bundle"] --> ENC["Encrypt as a drop<br/>key K made here"]
  end
  RD <-- "sealed handshake,<br/>then K" --> RS
  RD <-- "ciphertext" --> BL
  RS <-- "sealed handshake,<br/>then K" --> SD
  BL <-- "ciphertext" --> SD
  WEB == "page code: browser senders<br/>must trust this" ==> SD
```

The QR code or link goes straight from the receiver's screen to the sender's camera. It does not pass through the relay.

### 3.2 One transfer from start to finish

```mermaid
sequenceDiagram
  autonumber
  participant S as Sender
  participant X as Relay
  participant R as Receiver's phone
  R->>X: Open a request (random ID, limits, no label)
  R-->>S: QR code: address, ID, public key, QR key, label
  Note over S: Reads that Ember does not know who is asking.<br/>Adds files, covers, stamps, sets the time limit
  S->>X: Join with proof of work and join token
  X->>R: A sender is ready
  S->>R: Handshake 1
  R->>S: Handshake 2, with a sealed promise of the receiver's number
  S->>R: The sender's number, and "3 files, 4 MB, pictures"
  R->>S: The receiver's number (the sender checks the promise)
  Note over S,R: Both screens show the same six digits. People compare
  S->>R: Sender pressed Yes
  R->>S: Receiver pressed Yes
  S->>X: Create the drop (nothing uploaded yet)
  S->>R: Drop ID and key K, sealed
  R->>S: Stored
  Note over S,R: The conversation ends here
  S->>X: Upload the encrypted parts
  Note over S: Private ticket: cancel, or see the receipt
  R->>X: Open: claim, download, verify, report
```

All messages between sender and receiver pass through the relay, which sees only sealed blocks of equal size.

**Why K is sent before the upload:** after step 13 the two devices no longer need each other. The receiver can put the phone away, lose signal or restart it, and the upload still arrives. K is useless without the encrypted parts, and cancelling removes those.

### 3.3 Reused and new

| Reused unchanged | New |
|---|---|
| Drop encryption, padding, bundles, parts | Request and session endpoints on the relay |
| Upload, claim, finish, delete, expiry | Handshake and match code in the Rust core |
| Receipts and the delete token | Request link (`/r/`) and private ticket link (`/t/`) |
| Proof of work, size limits, takedown by ID | Rust core built for browsers, used only by the sender page |
| Resumable upload and download on Android | Encrypted storage for received keys on Android |

The existing page for opening drops keeps its current code. The sender page is a separate bundle.

---

## 4. Receive requests

### 4.1 The request link

```
https://<relay>/r/<requestId>#<payload>
```

The part after `#` is never sent to the relay.

| Offset | Size | Field |
|---|---|---|
| 0 | 1 | Version, `0x01` |
| 1 | 1 | Flags, all `0`. Unknown flags are refused |
| 2 | 32 | The request's public key, new for every request |
| 34 | 16 | The QR key: random, proves that the sender has seen this code |
| 50 | 1 | Accepted kinds: pictures, PDFs, text files, other |
| 51 | 1 | Longest time limit the receiver can use, in hours, 1 to 12 |
| 52 | 1 | Label length in bytes, 0 to 80 |
| 53 | n | Label, UTF-8 |

| Label | Link length | QR code |
|---|---|---|
| None | 122 characters | 45 by 45 |
| 20 Latin letters | 149 | 49 by 49 |
| 40 Latin letters | 175 | 53 by 53 |
| 80 bytes, for example 26 Hindi letters | 229 | 61 by 61 |

Today's drop QR code is 41 by 41 at the same address length.

**The link only allows sending.** It cannot list, read or delete anything, and it does not show whether others have used it. The label travels only in the link, so the relay never learns it.

### 4.2 Life of a request

```mermaid
stateDiagram-v2
  [*] --> Open: Show the code
  Open --> Paused: Too many comparisons
  Paused --> [*]: New code replaces the request
  Open --> Closed: Receiver closes it
  Open --> Closed: Time runs out
  Paused --> Closed: Time runs out
  Closed --> [*]: Private key wiped
  note right of Closed
    Accepted transfers are not affected.
    They are ordinary drops with their own time limit.
  end note
```

### 4.3 Limits

| Limit | Proposed | Enforced by |
|---|---|---|
| Request open for | 15 minutes to 12 hours, 1 hour by default | Relay |
| Accepted transfers | 20 per request | Receiver's phone |
| Comparisons open at once | 3 | Receiver's phone |
| Senders waiting | 10 | Relay |
| Codes shown in total | 60, then the request pauses | Receiver's phone |
| Time to compare | 2 minutes | Both devices |
| Waiting for a turn | 5 minutes | Sender's device |
| Finishing the handshake after the turn starts | 60 seconds | Both devices |
| Life of a session | 10 minutes | Relay |
| Session messages | 16, each padded to 1,024 bytes | Relay |
| One transfer | 20 files, 50 MB | As today |

### 4.4 Keeping senders apart

- Every sender gets a separate session with its own token. No sender endpoint lists or counts sessions.
- A request that is closed, expired or full gives the same answer to a sender: "This request is not taking files."
- A waiting sender reads "Waiting for them to be ready", never "You are third".
- Every transfer has its own key K. Knowing one says nothing about another.
- Files from two senders are never joined into one bundle.

What remains visible: someone who tries repeatedly could guess that a request is busy from the delay.

---

## 5. What the sender controls

### 5.1 Time limit and open once

- The sender picks any time up to the request's longest limit. The relay's absolute limit stays 12 hours.
- The receiver may set a longest limit but **not a shortest one.** A demanded minimum would hand the decision back to the person asking.
- The transfer's time is separate from the request's. A file sent at 19:55 for 2 hours outlives a request that closes at 20:00, and the sender sees the exact end time before sending.
- Open once is on by default. With it off, the receipt says "Cannot be known", as today.

### 5.2 Cancelling

| When | What cancelling does | What the sender is told |
|---|---|---|
| Before both pressed Yes | Ends the session | "Nothing was sent" |
| While uploading | The relay deletes the parts that arrived | "Cancelled. The relay reports it deleted" |
| Uploaded, not opened | The relay deletes the drop. The key the receiver holds opens nothing | The same |
| While being opened | Stops the parts not yet fetched | "Cancelled while it was being opened. They may have part or all of it" |
| After the report | Nothing | "Too late to cancel" |

**Limit:** the receiver's phone downloads only when the person taps Open. A modified app could download at once. With open once on, that shows up as "Opening started". With it off, the sender cannot see it.

### 5.3 The private ticket

A browser sender has no app, so closing the page would lose control of the transfer. The ticket is a separate link:

```
https://<relay>/t/<dropId>#<management token>
```

- **It can** cancel the transfer and show the receipt.
- **It cannot** open the files. The key K is never in it.
- It uses today's delete token, so the relay needs no new permission system.
- It is offered after the upload completes, as a link to copy or share. Nothing is stored on a shared computer without asking. The open tab keeps it until the tab is closed.
- It stops being useful one hour after the transfer's time limit, when the relay forgets the reason.

**Browser history:** opening a link can leave it in the browser's history, and some browsers sync history between devices. The page removes the private part from the address bar after reading it, which does not guarantee removal everywhere. This is one reason why K must not be in a ticket.

App senders get the same control in Activity, as today.

### 5.4 Where Cover and Stamp fit

```mermaid
flowchart TB
  A["Add files"] --> B{"Picture?"}
  B -- yes --> C["Cover and Stamp (optional)"]
  B -- no --> D["Remove hidden details where supported"]
  C --> E["New picture from visible pixels, new name"]
  E --> G["What they'll see"]
  D --> G
  G --> H["Compare the code"]
  H --> I["Encrypt and upload"]
```

- Preparation finishes **before** the session starts, so nobody waits while someone covers an ID number.
- The step takes one file and returns a new one. The original is only read.
- The stamp can suggest the request's label ("For: Flat viewing, 28 Dec 2026"). The sender can change it, because the label comes from someone unverified.
- Both tools stay behind their switch in release builds until Phase 2D is approved.
- In the browser, PDF and picture cleaning would use the same Rust code as the app. Files that cannot be cleaned are named as such, as today.

---

## 6. The match code

### 6.1 The rule

**No key and no file part leaves the sender's device until both people have pressed Yes.** Before that, the relay carries only the handshake, the two random numbers and a sealed summary: number of files, total size and kinds. Never names or previews.

The sender's own Yes is the one that protects the files. The receiver's Yes protects the receiver from files they did not ask for. A sender's device must never treat the other side's Yes as proof, because an attacker in the middle could send it.

### 6.2 How the code is made

| Step | Message | Purpose |
|---|---|---|
| 1 | Sender starts a Noise handshake (`NKpsk0`) using the public key and QR key from the code | Only someone who saw the QR code can get past this step |
| 2 | Receiver completes it and includes a **commitment**: a fingerprint of a random number it has already chosen | The receiver can no longer change its number |
| 3 | Sender reveals its own random number and the summary | |
| 4 | Receiver **counts and shows the code**, then reveals its number | The sender checks it against the commitment |

The code is the first 8 bytes of `BLAKE2b("ember-match-v1", handshake hash, both numbers)`, reduced to six digits and shown as `482 193`. The handshake covers the relay address, request ID, keys, limits and label, so a change to any of them changes the code or stops the handshake.

**Why the commitment is needed.** Without it, an attacker between the two could try millions of values privately until both codes agree. With it, each try happens in the open and has a one in a million chance.

**Why the receiver commits, and not the sender.** Whoever reveals last can see the final code and quietly give up if it does not suit them. Anyone with the QR code can start sessions with the receiver, so the receiver must be last: every code an attacker learns has already been counted and shown on the receiver's screen. This order is why the limit of 60 codes works.

### 6.3 The odds

Chance that at least one forged comparison agrees, if the attacker uses every try:

| Codes shown | Four digits | Six digits |
|---|---|---|
| 1 | 0.01% | 0.0001% |
| 20 | 0.2% | 0.002% |
| 60, the limit | **0.6%** | **0.006%** |
| No limit | Certain in time | Certain in time |

Codes are revealed only while the request screen is open on the receiver's phone.

### 6.4 What a matching code means

| Situation | Result | Is the sender protected? |
|---|---|---|
| QR swapped for another Ember request | The receiver's phone shows no such code | **Yes**, if they look at the phone |
| Attacker relays between both people on real Ember pages | The codes differ, apart from the odds above | **Yes**, if they compare |
| Sender scanned the wrong person's code | The codes differ or are missing | **Yes** |
| **QR opens a copy of Ember on another address** | **The codes can match** | **No.** The false page can act as a genuine sender towards the receiver and show that code. It also has the files |
| **The relay itself is dishonest, sender uses a browser** | **The codes can match** | **No.** The relay supplies the page |
| The relay is dishonest, both use the Ember app | The relay cannot take part, as long as it has not seen the QR code | **Yes** |
| The person asking is a scammer | The codes match | **No.** The code says nothing about honesty |

**In one sentence:** a match shows that these two devices are talking to each other, if both run genuine Ember software. It does not show who anyone is, whether they are honest, or what happens to the files afterwards. It does not need to be kept private, and can be read out loud.

**Protection against the fake address**

- The receiver's screen shows the relay address in large type under the QR code: "Their phone should show **links.example.org**".
- The sender's page asks them to compare the address first, then the code.
- The Ember app opens requests only for its own relay address, and names any other.
- Requests are short, and Ember offers no printing.

These help people notice. They do not make it impossible.

### 6.5 Saying no

```mermaid
stateDiagram-v2
  [*] --> Preparing
  Preparing --> Queued: Continue
  Queued --> Connecting: The receiver's phone is ready
  Queued --> Stopped: 5 minutes passed
  Connecting --> Comparing: Both numbers checked
  Connecting --> Stopped: No answer in 60 seconds
  Connecting --> Stopped: A check failed
  Comparing --> Waiting: This person pressed Yes
  Waiting --> Sending: The other pressed Yes, key stored
  Comparing --> Stopped: No, stop
  Comparing --> Stopped: 2 minutes passed
  Waiting --> Stopped: The other said No, or 2 minutes passed
  Sending --> Sent: Upload complete
  Sending --> Cancelled: Sender cancels
  Sent --> Cancelled: Sender cancels in time
  Stopped --> [*]: Nothing was sent
```

| Event | Sender reads | Receiver reads |
|---|---|---|
| Sender presses No | "Stopped. Nothing was sent. Do not use that QR code again. Ask them to show you a new one on their phone." | "They stopped. Nothing was sent. If the codes differed, show a new code." |
| Receiver presses No | "They stopped. Nothing was sent." | "Stopped. Nothing was accepted." and a "Show a new code" button |
| Two minutes pass | "Nobody confirmed in time. Nothing was sent." | The card closes |
| A check fails | "This could not be verified, so nothing was sent. Ask for a new code." | The card closes and is counted |
| Request closed | "This request is not taking files." | |

- Doing nothing always means No.
- Stopping is final for that session. The page never retries by itself, because silent retries would hand an attacker more tries.
- Yes is never preselected.

### 6.6 Choice of cryptography

| Option | For | Against |
|---|---|---|
| **A. Noise `NKpsk0` with the `snow` library, plus the commitment above** (recommended) | A named, published handshake. Ember already uses this library for chat, and ADR 0008 chose Noise over hand-built combinations. The same Rust code runs in the app, browser and tests | Needs the Rust core in the browser. The commitment and code are still our own combination |
| B. libsodium key exchange and hashing | No new code in the browser | A hand-built protocol, which an earlier review of Ember rejected for chat |
| C. HPKE (RFC 9180) for sealing | A published standard | Seals a message but gives no conversation to compare, and adds a library on both sides |

**Why include the QR key.** With it, K stays protected from anyone who records the relay's traffic but never saw the QR code, even if the key exchange itself were broken one day. That keeps today's property, where K never reaches the relay in a form it could ever open.

**Published background for the reviewer:** [Vaudenay, short authenticated strings (CRYPTO 2005)](https://iacr.org/archive/crypto2005/36210303/36210303.pdf), [Pasini and Vaudenay (PKC 2006)](https://www.iacr.org/archive/pkc2006/39580401/39580401.pdf), [Lindell, numeric comparison in Bluetooth (2009)](https://eprint.iacr.org/2009/013), [Noise Explorer, NKpsk0](https://noiseexplorer.com/patterns/NKpsk0). Lindell's paper gives a proof for Bluetooth's six-digit comparison, which has a similar shape. Ember's version is not identical, so the proof does not carry over by itself.

---

## 7. Security and privacy

### 7.1 Trust boundaries

| Who | Trusted for | Not trusted for |
|---|---|---|
| The sender's device | Files before encryption | |
| The receiver's phone | Files after opening | Forgetting them. It can always keep a copy |
| The relay, towards app users | Being available, and reporting honestly | Content, keys, labels, names |
| The relay, towards browser senders | **Also the page code, and so the files** | |
| The QR code | Nothing until the address and code are compared | |
| The other person | Nothing. Ember does not know who they are | |

### 7.2 Threats

These continue the numbering of `docs/threat-model.md`.

| ID | Threat | Protection | What remains |
|---|---|---|---|
| T20 | **Fake request** ("Bank KYC") | The page always says Ember does not know who is asking. The label is quoted as their words, with no logo, link or styling. Warning never to send passwords, one-time codes or PINs. Report button. 12 hours at most | A convincing person can still persuade someone |
| T21 | QR swapped for another Ember request | Match code | People who press Yes without looking |
| T22 | **QR leads to a copied website** | Address shown on the receiver's screen, app checks the address, no printed codes | **The code does not detect it** |
| T23 | Attacker relays between two people | Commitment, six digits, 60 codes at most, receiver counts before revealing | 0.006% per request at worst, if the review confirms the design |
| T24 | Dishonest relay, app users | Public key and QR key travel outside the relay | It can block, delay, and report falsely |
| T25 | **Dishonest or hacked relay, browser senders** | Separate small bundle, strict content policy, no outside scripts, published fingerprints of each release, app recommended for sensitive files | **It could copy files.** Cannot be fully removed |
| T26 | Someone photographs the QR code and sends unwanted files | Nothing arrives without the receiver's Yes. No previews before accepting | They can fill the queue until the request is closed |
| T27 | Spam and flooding | Proof of work and address limits for joining, 10 waiting, small fixed messages, "Show a new code" | A determined attacker can disturb one request |
| T28 | Malicious files | Never opened automatically. Names cleaned. Contents checked against the declared kind after decryption. Programs such as APKs get their own warning. Pictures decoded only after Open | Ember does not scan for malware, and says so |
| T29 | One sender learns about others | Separate sessions and keys, equal answers | Delays may hint that a request is busy |
| T30 | Stolen ticket link | Can only cancel or read the receipt | Someone could cancel the transfer |
| T31 | Received keys taken from the phone | Encrypted with a key from Android's Keystore, no backup, wiped after opening or expiry | An unlocked or compromised phone |
| T32 | Many people behind one address (shop Wi-Fi, mobile networks) hit the limits | Separate, adjustable limits for joining. Per-request limits first, address limits second | Tuning needs real traffic |
| T33 | False "opened" report | Worded as a report now. Optional proof in section 10.2 | See section 10 |

### 7.3 What the relay can see

| Data | Kept | For how long |
|---|---|---|
| Request: random ID, open and close time, two token fingerprints | On disk | Until it closes |
| Session: random ID, token fingerprint, sealed messages | **Memory only** | 10 minutes at most |
| Drop: as today | On disk | As today |
| Access log: address, time, route pattern without IDs | As today | As today, 30 days by default |
| Whether the receiver is connected | Memory only | While connected |

**Never sent to it:** label, accepted kinds, file names, number of files, match code, whether people pressed Yes or No, K, or that a drop belongs to a request.

**What it could still work out:** someone watching the relay live could link a session to the drop created seconds later from the same address. The design avoids recording this link, but cannot hide it.

The privacy policy, `privacy-and-logging.md` and the terms need matching changes, and the lawyer's open questions about logs and intermediary status apply here too.

### 7.4 Limits of the browser

| Limit | Consequence | Design answer |
|---|---|---|
| The page comes from the relay | T25 | Stated on the page before files are added |
| JavaScript cannot reliably wipe memory | Files and keys may stay in memory until the tab closes | Work in 1 MB pieces, drop references early, no storage |
| Extensions can read pages | They can see files and the code | Stated in help. Cannot be prevented |
| Closing the tab loses the upload | See section 8 | Warning before leaving |
| Browsers inside other apps may block file choosing | The sender gets stuck | Detect it and say "Open this in your browser" |
| Pages may be stored for an hour today | An old script could meet a new page | Version in every file name, with integrity checks in the page |

### 7.5 What stays guaranteed

- Content is encrypted before upload with the existing drop format, unchanged. That format has not had an outside audit yet either.
- The relay never receives K, a passphrase, a name or a label in readable form.
- A changed or incomplete file is never shown.
- Reading a link never uses it up. Every action needs a tap.

**What changes:** until now K never touched the relay at all. In Receive it passes through, sealed. This is the main reason for the outside review.

---

## 8. Reliability

### 8.1 What happens when something breaks

| Situation | Behaviour |
|---|---|
| Sender loses signal while waiting, connecting or comparing | Reconnects within the time limits in 4.3. After that: stopped, nothing sent |
| Sender loses signal while uploading | Continues from the failed part, as on Android today. The relay keeps parts for 1 hour |
| Browser tab closed during upload | The transfer is lost. The relay removes the parts within the hour. The receiver sees "This never finished arriving". Trying again needs a new comparison |
| Phone locks during a browser upload | The page asks the system to keep the screen on where supported, and resumes when shown again |
| Receiver loses signal before storing K | The sender deletes the empty drop: "They went offline. Nothing was sent" |
| Receiver loses signal, or the app closes, after storing K | No effect on the upload. It appears when Ember opens |
| Receiver's app closes while a request is open | The request survives, because its keys are stored encrypted. Open comparisons stop. Senders read "They are not connected right now" |
| Request expires during a comparison | The comparison stops. During an upload: no effect |
| Relay restarts | Sessions are lost and people compare again. Requests and drops survive |
| Two senders get the same code at the same time | The later one is stopped, and that person taps Continue again |

### 8.2 Several senders at once

```mermaid
flowchart TD
  Q["QR code on the receiver's phone"] --> A["Sender A"]
  Q --> B["Sender B"]
  Q --> C["Sender C"]
  A --> SA["Session A<br/>code 482 193"]
  B --> SB["Session B<br/>code 017 554"]
  C --> W["Waiting: Not ready yet"]
  SA --> R["Receiver sees one card per code<br/>and answers each on its own"]
  SB --> R
  R --> DA["Drop A, key A"]
  R --> DB["Drop B, key B"]
```

The sender reads their code out, and the receiver finds the card with it. Uploads run independently after that. The approved match screen stays as it is for one sender. A second card appears only when someone else is ready.

### 8.3 Devices and browsers

| Topic | Requirement |
|---|---|
| Memory | Sender page keeps at most a few 1 MB pieces at a time. Files are read twice, never loaded whole |
| Proof of work | In a background worker, so the page stays usable |
| Pictures for covering | Same size limit as the app, one picture at a time |
| Needed features | WebAssembly, secure random numbers, reading files in pieces. Checked first, with a clear message if missing |
| To be tested | Chrome and Samsung Internet on Android, Safari and Chrome on iPhone, Firefox. A phone with 2 GB of memory. iPhone Lockdown Mode, whose effect I could not confirm |

### 8.4 Background limits

- **Receiver:** comparing needs Ember on the screen, which is intended. Ember has no push messages, because that would need Google services. New transfers appear when the app is opened.
- **Browser sender:** phones pause hidden pages. The upload waits and continues when the page is shown.
- **App sender:** as today, an upload stops if Android ends the app.

### 8.5 Background upload recovery: a future requirement

Not part of 2C. Requirements for a later phase:

1. **Continue after the app has been ended.** Write the encrypted parts to private storage first, then upload from there. Saving the encryption state itself is riskier and not needed.
2. **Keep only what is needed:** drop ID, management token, next part and K, encrypted with a Keystore key and wiped when finished.
3. **Use Android's own tools.** On Android 14 and later, [user-initiated transfer jobs](https://developer.android.com/develop/background-work/background-tasks/uidt). On older versions, a foreground service. Android 15 limits that kind of service to [6 hours in 24](https://developer.android.com/develop/background-work/services/fgs/timeout) for apps that target it.
4. **Show a notification** without file names, with a Cancel button.
5. **Respect the relay's one-hour limit** for unfinished uploads, or change that limit deliberately.
6. **Needs its own tests:** ending the process at every step, full storage, restart, battery saver, and several phone brands.

---

## 9. User flows

### 9.1 In person

| Step | Receiver, in the app | Sender, in a browser |
|---|---|---|
| 1 | Receive, "Ask for files", label and time | |
| 2 | Shows the QR code with the address under it | Points the camera at it |
| 3 | | Reads: "Someone needs files from you. Ember does not know who." Label, limits, address |
| 4 | | Adds files, covers and stamps, sets the time limit |
| 5 | "Someone is ready" | "Continue" |
| 6 | "Do they see this code?" 482 193, "3 files, 4 MB, pictures" | "Do they see this code too?" 482 193 |
| 7 | "Yes, it matches" | "Yes, it matches" |
| 8 | "On its way" | Progress, then the ticket and "Keep this ticket" |
| 9 | "Ready to open", with the sender's time limit | |
| 10 | Opens and saves | Ticket: "Reported opened, 14:32" |

### 9.2 On a call

The receiver shares the link in a chat instead of showing it. Both stay on the call and read the code aloud. The page adds: "Compare on a call, not in the same chat", because someone who can change messages in the chat could change the code there too.

### 9.3 Changes to approved screens

The look stays. Only these details change:

| Screen | Change |
|---|---|
| Request open | One line with the relay address. A "Someone is ready" row |
| Match code, both sides | Six digits. A second card when two senders are ready |
| Receive setup | "Accepts" becomes "Pictures, PDFs and text files". "Until you open the files" stays correct |
| New small states | Waiting, stopped, not connected, "On its way", "Never finished arriving" |

---

## 10. Existing issues

### 10.1 Receipt wording: corrected

Today anyone who knows a drop's ID can claim it and report it as opened. I did this against a local relay with neither the key nor a download, and the receipt changed to opened. Ember needs the full link to learn the ID, so a stranger cannot do it, but the relay itself or a faulty app could.

| Before | Now |
|---|---|
| Opened | **Reported opened** |
| Their device confirmed it, 14:32 | **An opening was reported, 14:32** |
| (nothing) | **The report came through the relay. It does not prove who opened this, or that anyone read it.** |
| No opening confirmed | **No opening reported** |
| Started, not confirmed yet | **Someone started. Nothing reported yet.** |

This is a separate commit in the app, demo, README, spec and privacy policy. The ticket still tears only on that report.

### 10.2 Optional: proof that the key was used

The receiver's app could send a value that only someone holding K can calculate, and the sender's app could check it. "Reported opened" would then rule out a false report from the relay or anyone without the key.

It still would not prove that a person read anything, or who they were. It uses K for a new purpose, so it needs the same outside review. **I recommend including it in that review, and shipping it only if the reviewer agrees.**

### 10.3 Previews after expiry: evaluation

Today the name and small picture of a sent transfer stay on the phone for one hour after expiry, and Android may be about 15 minutes late.

| Option | Good | Bad |
|---|---|---|
| Keep as is | Easy to recognise in the list | A picture of an ID stays an hour longer than the transfer |
| **Remove the picture when the transfer ends in any way. Keep the name for the hour** (recommended) | The most sensitive part goes first. The receipt stays readable | Finished entries show a plain icon |
| Remove both at once | Least data | "Something was opened at 14:32" helps nobody |

The hour itself should stay. The relay keeps the reason for the same hour, so a last-minute opening can still be learned. Not changed yet.

### 10.4 Found while reading the code

These are small, exist today, and should be fixed in milestone C1. None has been changed.

| Issue | Effect | Fix |
|---|---|---|
| Cancelling does not wait for an opening that finishes in the same instant | A receipt could say "You cancelled it" although it was opened. Found by reading the code, not reproduced | Same lock for both, and the first reason stays |
| `app.js` may be stored for an hour while the page is always fresh | After an update, a new page can meet an old script | Version in file names |
| All creation shares 60 tries per 15 minutes and address | A shop's Wi-Fi could reach it | Separate limits |
| At the largest text size, the label "Opening" on a receipt breaks inside the word | Cosmetic | Put the label above the value |

---

## 11. Larger files later

The 50 MB limit stays. Nothing here depends on it:

- The limit is a relay setting. No format in this design stores a maximum.
- Sessions carry only K and the drop ID, whatever the size.
- The sender page encrypts and uploads piece by piece, so memory use does not grow with size.
- Sender and receiver are independent after the comparison, which long uploads need.
- What would need work: the one-hour upload limit, background upload (8.5), the 10-minute opening window, ZIP sizes above 4 GB, and the existing browser page, which still holds a whole file in memory when opening.

---

## 12. Specialist review

### 12.1 What must be reviewed

| # | Area | Main question |
|---|---|---|
| V1 | Match code (6.2) | Do the commitment, message order and code give the odds in 6.3, including many sessions at once? |
| V2 | Handshake | Is `NKpsk0` the right pattern? Is the 16-byte QR key expanded correctly? Are invalid public keys refused? |
| V3 | Link binding | Does the handshake cover everything the sender is shown? |
| V4 | Sending K | Can K leave the device before the sender's Yes, in any order of messages, or after an error? |
| V5 | Libraries | `snow` and `dryoc` updates on `claude/security-deps`. A failed handshake must never be reused |
| V6 | Browser build | Random numbers, timing and memory of the Rust core in WebAssembly |
| V7 | Storage on Android | Request keys and K, encrypted with a Keystore key |
| V8 | Page delivery | Whether separate hosting of the page or published fingerprints meaningfully reduce T25 |
| V9 | Opening proof (10.2) | Is using K this way safe? |
| V10 | Relay | Session isolation, tokens, limits, equal answers |

### 12.2 Who and what

- V1 to V6 and V9: a cryptographer with experience in **key exchange and short code comparison**. General penetration testing is not enough.
- V7, V8 and V10: an application security reviewer.
- They receive this document, a precise specification, test vectors, the attack simulators from section 13 and read access to the code.
- They deliver a written report. Every serious finding is fixed and checked again.
- Separately, a **lawyer** on collecting identity documents, logs, takedown times and the wording of warnings.

### 12.3 Gates

| Gate | Needed before |
|---|---|
| G1: your approval of this design | Any 2C code |
| G2: reviewer agrees with V1 to V4 **on paper** | Building the app and browser screens on top of it |
| G3: library updates reviewed and merged | Any release that contains Receive |
| G4: full report, serious findings fixed | Turning Receive on in a release build |
| G5: usability results (13.3) meet the target | Turning Receive on in a release build |
| G6: legal answers | Public launch |

Until G4 and G5, `ASK_FOR_FILES` stays off in release builds, and the relay refuses requests unless started with a test option.

---

## 13. Tests

### 13.1 Security

- **Attack simulators:** a person in the middle who tries to match codes, a relay that changes, repeats, reorders and drops messages, a sender without the QR key, and a receiver who changes its number after committing. All must fail in the expected way.
- Statistical test that forged matches happen no more often than calculated, using a shortened code so that it can be measured.
- K and file parts never leave before the sender's Yes: checked for every order of messages, and for every error.
- Every codes-shown count happens before the number is revealed, including after a crash.
- Random and damaged input for the link, every message and the ticket.
- Search of all relay storage, logs and output for labels, names, keys and codes.
- Two senders: neither can read, count or affect the other, with every endpoint tried using the wrong token.

### 13.2 Function and reliability

- Shared test vectors for Rust, Android and browser, in both directions.
- Transfers from Chromium, Firefox and WebKit to Android, and from Android and the command line.
- Every row of table 8.1, by cutting the connection at every step.
- 10 senders at once, with uploads overlapping.
- 50 MB and 20 files on a phone with 2 GB of memory, with peak memory recorded.
- Existing drops, links and older apps keep working.
- Expired, closed, full and unknown requests give senders the same answer.

### 13.3 With people

At least 10 pairs who have not used Ember. Some comparisons show **wrong codes on purpose**, and some QR codes open a different address.

| Measure | Target to propose to the reviewer |
|---|---|
| Notice a wrong code | Everyone. If anyone presses Yes, change the screen and test again |
| Notice a wrong address | Measured, not assumed. Expect this to be poor |
| Understand that Ember does not know who is asking | 9 of 10 |
| Finish a transfer without help | 9 of 10 |
| Know how to cancel afterwards | 8 of 10 |

If people press Yes without looking, the next version to test asks the sender to **type** the code from the receiver's screen. That is stronger, but harder with several senders at once.

### 13.4 On real phones

Scanning in bright and dim light, TalkBack, large text, slow mobile data, and at least one phone each from Samsung, Xiaomi and a low-cost brand, plus an iPhone as a sender. None of this can be done in the current environment.

---

## 14. Milestones and decisions

### 14.1 Milestones

```mermaid
flowchart TB
  C0["C0<br/>Your approval"] --> C1["C1<br/>Fix 10.3, 10.4"]
  C0 --> C2["C2<br/>Exact specification<br/>and vectors"]
  C2 --> P{{"Paper review<br/>G2"}}
  C2 --> C3["C3<br/>Core and attack<br/>simulators"]
  C3 --> C4["C4<br/>Relay and<br/>command line"]
  P --> C5["C5<br/>Android receiver"]
  C4 --> C5
  P --> C6["C6<br/>Browser sender<br/>and ticket"]
  C4 --> C6
  C5 --> C7["C7<br/>App sender,<br/>Cover and Stamp hooks"]
  C6 --> C7
  C7 --> C8["C8<br/>Hardening, phones,<br/>people"]
  C8 --> L{{"Full review<br/>G3, G4, G5"}}
```

| Milestone | Done when |
|---|---|
| **C1** Existing issues | Fixes and tests merged into the working branch |
| **C2** Specification | Every byte described, vectors published, ready to send to the reviewer |
| **C3** Core | Handshake and code in Rust, all simulators fail to break it, browser build runs the same vectors |
| **C4** Relay and command line | Two command-line clients complete a transfer. Isolation and limit tests pass |
| **C5** Android receiver | Create, compare, accept, open, close, restart. Off in release builds |
| **C6** Browser sender | Full flow in three browser engines, ticket, cancel, interruptions |
| **C7** App sender | App to app. Cover and Stamp connected but still switched off for release |
| **C8** Hardening | Load, memory, real phones, usability test |

I would pause for your review after C2, C4 and C6.

### 14.2 Decisions for you

| # | Question | My recommendation |
|---|---|---|
| 1 | Six-digit code instead of four? | **Yes** |
| 2 | Show the relay address under the QR code? | **Yes.** It is the main defence against a copied site for people without the app |
| 3 | Files only, no text messages through a request? | **Yes** for the first release |
| 4 | Requests open for 1 hour by default, instead of 6? | **Yes** |
| 5 | Use Ember's Rust core in the browser for sending? | **Yes** |
| 6 | Remove the small picture as soon as a transfer ends? | **Yes** |
| 7 | Include the opening proof in the outside review? | **Yes** |
| 8 | Who will do the specialist review? | Start looking now. It decides when Receive can launch |

---

## Appendix A: relay endpoints

New endpoints only. Everything about drops stays as in protocol spec section 7. Error answers follow the existing form.

| Method and path | Permission | Purpose |
|---|---|---|
| `GET /r/{id}`, `GET /t/{id}` | none | The sender page and the ticket page. Changes nothing |
| `POST /v1/requests` | Proof of work | Open a request. Body: time limit, fingerprints of the join token and the owner token. Returns the ID and closing time |
| `GET /v1/requests/{id}/events?after=&wait=` | Owner token | New sessions and messages for the receiver. Waits up to 25 seconds |
| `DELETE /v1/requests/{id}` | Owner token | Close |
| `POST /v1/requests/{id}/sessions` | Join token and proof of work | Start a session with handshake message 1. Returns the session ID and session token |
| `GET /v1/sessions/{id}/messages?after=&wait=` | Session token | Messages for this sender only |
| `POST /v1/sessions/{id}/messages` | Session token or owner token | Send one sealed message of exactly 1,024 bytes. Repeating the same number is harmless |
| `DELETE /v1/sessions/{id}` | Session token or owner token | Stop |

- A request that is closed, expired, full or unknown answers `410` to a sender, with the same body.
- Tokens are 32 random bytes or derived as below. The relay stores fingerprints only and compares them in constant time.
- Requests are stored like drop records. Sessions are kept in memory.
- Takedown and reports accept a request ID, in addition to drops.
- The access log gains these route patterns, without IDs.

## Appendix B: keys and messages

For the reviewer. Exact bytes follow in milestone C2.

| Name | How it is made | Who has it |
|---|---|---|
| Request key pair | Random X25519 pair for each request | Private part: receiver's phone. Public part: QR code |
| QR key `J` | 16 random bytes | Anyone who saw the QR code |
| Join token | `BLAKE2b(key = J, "ember-join-v1")` | The same, and the relay sees it when a sender joins |
| Noise PSK | `BLAKE2b(key = J, "ember-psk-v1")`, 32 bytes | Anyone who saw the QR code. Never the relay |
| Prologue | `"ember-receive-v1"`, relay address, request ID, complete link payload | Both sides, not private |
| Commitment | `BLAKE2b("ember-commit-v1", session ID, receiver's 32-byte number)` | Sent inside handshake message 2 |
| Match code | Section 6.2 | Both screens |
| K | As today, 32 random bytes for each drop | Sender, then receiver |

| # | Direction | Content, always padded | Sent when |
|---|---|---|---|
| 1 | Sender to receiver | Noise message 1, empty payload | Sender pressed Continue |
| 2 | Receiver to sender | Noise message 2 with the commitment | A comparison place is free and the request screen is open |
| 3 | Sender to receiver | Sender's number, summary | Message 2 is valid |
| 4 | Receiver to sender | Receiver's number | The code has been counted, saved and shown |
| 5 | Sender to receiver | Yes or stop | The person decided |
| 6 | Receiver to sender | Yes or stop | The person decided |
| 7 | Sender to receiver | Drop ID, K, time limit, open once | **Own Yes given and message 6 is Yes** |
| 8 | Receiver to sender | Stored | K has been written to encrypted storage |

Messages 5 and 6 can arrive in either order.

Rules: one handshake state is used once and dropped after any error. Messages out of order end the session. Every message has a version, and unknown versions end the session with "Update Ember".
