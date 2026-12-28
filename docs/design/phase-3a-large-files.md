# Phase 3A: large-file transfers

- **Status:** proposal for the owner. Nothing here is implemented. Not a security approval.
- **Date:** 28 December 2026
- **Question:** can Ember go from 50 MB to 2 GB, and later 5 to 10 GB, on budget Android phones and ordinary mobile networks?

## 1. Recommendation

**Build for 2 GB. Release 250 MB, then 1 GB. Open 2 GB only when real phones have shown that it works. Do not plan for 5 to 10 GB.**

| | Recommendation |
|---|---|
| Android app | 250 MB first, 1 GB next, 2 GB behind a gate (section 13) |
| Browser | 250 MB first. 1 GB later where the browser can store it. Never in private windows |
| Command line | Same as the app |
| 5 to 10 GB | Not planned. See section 1.2 |

### 1.1 What the evidence says about 2 GB

| Question | Finding |
|---|---|
| Is encryption too slow or too hungry? | **No.** Today's core and relay moved 2 GB in a test with 9 MB of memory in the client and 18 MB in the relay |
| Is it too expensive? | **Not if file content is served from the right place.** 1,000 transfers of 1 GB a day cost about $65 (₹6,100) or $3,100 (₹2,88,500) a month, depending on the provider |
| Does the app cope? | **No.** An upload dies with the app, and receiving several files needs three times their size in free space |
| Do the time limits cope? | **No.** An open-once transfer ends 10 minutes after someone starts. 2 GB in 10 minutes needs 27 Mbit/s without a break |
| Does our privacy cope? | **Not yet.** At this size the relay's own log can link a sender to a recipient (section 3, item 1) |

So the hard part is neither cryptography nor money. It is time, phone storage and staying alive in the background.

### 1.2 Why I challenge the target

1. **1 GB needs no change to the format.** The specification already allows 1 GiB. Everything above it changes a limit that receivers check, so it needs a new version of the rule and the reviewer's agreement.
2. **Time.** At 10 Mbit/s, 2 GB takes 27 minutes to send and as long again to receive. At 2 Mbit/s it takes over two hours each way.
3. **Space.** Saving 2 GB needs 4 GB free on the phone, even after the improvements proposed here.
4. **Abuse.** A free, private 2 GB link is attractive for piracy. The limit is part of the defence.
5. **5 to 10 GB breaks other things.** Our bundle form ends at 4 GiB. The core's size arithmetic overflows on 32-bit phones and in WebAssembly. At 2 Mbit/s, 10 GB takes 11 hours one way, which uses up the 12-hour limit.

## 2. What was measured

Throwaway tests on this development machine, outside the repository. A fast machine and a local connection: they show what is *possible*, not what a phone will do.

| Test | Result |
|---|---|
| Core, sealing and opening | 1,250 and 1,650 MB/s |
| Relay, 2 GB up and down | 6 seconds of processor time, 18 MB of memory one request at a time, 28 MB with four |
| Relay, log for that one transfer | 4,101 lines |
| Chromium 159, 1 GB through private file storage | works, +609 MB of memory |
| Chromium, private window | **fails before 1 GB**, although it reports 10 GB as available |
| Firefox 162, 1 GB | works, +152 MB of memory |
| Firefox, private window | **the storage is refused** |
| WebKitGTK 2.52 (Safari's engine family) | storage is off by default there, and failed when switched on. **Says nothing about Safari.** Needs a real iPhone and Mac |
| Today's 50 MB page in Firefox 162 and WebKitGTK 2.52 | works: several files, open once, passphrase |

Not measured: any real phone, Safari, a mobile network, encryption speed on a budget processor.

## 3. What stands in the way in this repository

### Must be fixed before any larger limit

| # | Finding | Where |
|---|---|---|
| 1 | **The log can link sender and recipient.** Every part is one log line with an address and a time. A 1.4 GB transfer leaves about 1,400 lines for the sender and the same number for the recipient. At 50 MB there are 51 possible counts, so this says little. At 2 GB there are 2,000 | `server/src/access_log.rs:140` |
| 2 | **No limit on downloads.** A transfer that can be opened more than once can be downloaded any number of times. Someone can run up the bill with one link | `server/src/routes.rs:549` |
| 3 | **No limit on disk.** Nothing checks free space or how much is reserved. A full disk stops every transfer | `server/src/storage/fs.rs:163` |
| 4 | **Fixed 10 minutes to open, fixed hour to upload** | `server/src/state.rs:47` |
| 5 | **The chosen time runs during the upload.** Someone who picks "1 hour" and uploads for 50 minutes leaves the recipient 10 | `server/src/routes.rs`, `create_blob` |
| 6 | **The whole log is read again every 30 seconds** to remove old lines. At millions of lines a day the relay would do little else | `server/src/access_log.rs:174` |
| 7 | **Shared addresses are punished.** A 2 GB upload costs about 200 of 300 units per 15 minutes. On a mobile network, where many people share one address, one person would block the rest | `server/src/rate_limit.rs:62` |
| 8 | **Uploads and downloads live in the open app.** There is no background work, and the key exists only in memory | `android/.../Upload.kt`, `EmberController.kt` |
| 9 | **Several copies on the phone.** Sending first copies every file. Receiving several files needs the bundle, the separate files and the saved copies: three times the size | `Download.kt:108`, `FileDropTransfer.kt:62` |
| 10 | **Wiping writes everything again.** Overwriting 2 GB with zeros takes long, wears the storage and achieves little on flash memory | `FileDropTransfer.kt:230` |
| 11 | **Metadata is kept in large files.** Cleaning stops at 8 MB and does not know video formats. A phone video often contains the place where it was taken. **This is already true at 50 MB** | `FileDropTransfer.kt:62` |

### Smaller, but in the way

- Record and part files are not written atomically. A crash at the wrong moment damages them (`fs.rs:142`).
- Parts are sent one at a time, which wastes time on slow connections with long delays.
- The limit is written down separately in the core, app, command line, texts and tests.
- The command line holds the whole transfer in memory (`tools/cli/src/main.rs:169`).
- The app refuses anything above 50 MB when receiving (`FileDropTransfer.kt:160`). Ember is not public yet, so no old versions have to be supported.

## 4. Recommended architecture

**The central idea: keep only encrypted parts on disk until everything has arrived.** No new cryptography, and no change to the format up to 1 GB.

```mermaid
flowchart TB
  subgraph S[Sender's phone]
    direction LR
    F[Chosen file] -->|seal once| Q[Encrypted parts on disk]
  end
  subgraph R[Relay, sees encrypted parts only]
    direction LR
    C[Control: limits, claims, expiry] --- P[Part store]
  end
  subgraph T[Recipient's phone]
    direction LR
    E[Encrypted parts on disk] -->|verify everything| V{Complete and genuine?}
    V -->|yes| O[Decrypt straight into the saved file]
    V -->|no| X[Delete, show nothing]
  end
  S -->|2 or 3 parts at a time| R
  R -->|2 or 3 parts at a time| T
```

### 4.1 Sending

1. Seal the file into encrypted parts in the app's private storage. This is bounded by the phone's storage speed, not by the network.
2. Upload two or three parts at a time, in any order. The relay already accepts that.
3. Delete each part once the relay has confirmed it.

**Why seal first?** An interrupted upload must never encrypt a part a second time with different content: the same key stream would be used twice, which can reveal both. Sealed parts on disk cannot change. If the app dies *during* sealing, that attempt is thrown away and starts again with a new key.

### 4.2 Receiving

1. Store encrypted parts as they arrive.
2. When all are there, read through them once and verify every part and the `FINAL` message. Nothing is shown yet.
3. Tell the relay that it is finished.
4. When the person saves, decrypt straight into the place they chose. Several files are written as separate files in the same pass.

This keeps the rule of specification 4.3 (nothing before `FINAL`) and improves on today: **no readable copy waits on the phone.**

### 4.3 Space needed on the phone

For a transfer of size X:

| | Today | Proposed |
|---|---|---|
| Sending | X, readable | X, encrypted, shrinking during the upload |
| Receiving one file | 2X | 2X, only the saved file readable |
| Receiving several files | 3X | 2X |

Before starting, Ember asks Android how much can be made available and says plainly when it is not enough: "This needs 2.1 GB. 1.4 GB is free."

### 4.4 Several files and archives

- The bundle form stays. It works up to 4 GiB in principle. No ZIP64 is needed at 2 GB.
- A bundle starts with checksums, so its files are read once before sealing. That adds a wait, shown as "Preparing".
- Archives (ZIP, RAR, 7z) are sent as ordinary files. Ember does not open or check them.

### 4.5 Compatibility

| Size | Format | Clients |
|---|---|---|
| up to 50 MB | unchanged | all |
| 50 MB to 1 GiB | unchanged, already allowed | updated app, page and command line |
| 1 to 2 GiB | same layout, higher limit | needs a specification change and review |
| above 4 GiB | new bundle form, new arithmetic | not planned |

An older client says "Update Ember to open this" instead of failing.

## 5. Background transfers on Android

| Need | Android 14 and newer | Android 8 to 13 |
|---|---|---|
| Continue in the background | User-initiated data transfer job. Not subject to the usual job quotas | Foreground service of type `dataSync` |
| Notification | required, with progress and Cancel | the same |
| Wi-Fi to mobile data | the job stops and continues. Parts already sent stay sent | watch the connection and go on |
| Low battery or heat | the system may stop it. Ember continues later | the same |
| Phone restarts | the job can be kept across a restart (to be proven by a test) | a notification: "Tap to continue" |

Android 15 limits `dataSync` services to 6 hours a day and forbids starting them after a restart. That is why newer versions use the transfer job. Both are part of Android itself: **no Google services are needed.** Google Play asks for a declaration and a short video for the service type.

**What the person controls:** Pause, Continue, Cancel, and "Wi-Fi only", which is the default above 250 MB.

**What has to be stored to survive a restart:** the key, the relay's token and the list of parts. The key would be protected with Android's Keystore, never backed up, and deleted when the transfer ends. Today it exists only in memory, so **this belongs in the outside review**.

**The notification never shows file names**, only "Sending, 43%".

**Honest limits.** "Force stop" ends everything until Ember is opened again. Some makers stop background work aggressively, and only tests on their phones will show how much.

## 6. Browser

### 6.1 How

Encrypted parts go into the browser's private file storage, are verified, and are then decrypted in place and handed over for saving. A `Blob`, as today, stays the way for 50 MB and less.

A useful side effect: **a reload no longer loses everything.** The key is in the link and never needs to be stored. Only the encrypted parts and the relay's token are.

### 6.2 Which browser can do what

| Browser | Private file storage | Largest size I would offer |
|---|---|---|
| Chrome and Edge, computer | since version 86, up to 60% of the disk | 250 MB, then 1 GB |
| Chrome, Android | since 109 | 250 MB. Keep the page open |
| Firefox | since 111, 10% of the disk and at most 10 GB | 250 MB, then 1 GB |
| Safari, Mac and iPhone | since 15.2 | **50 MB until tested on real devices** |
| Any private window | unreliable or refused | 50 MB |

The page tests the storage *before* it claims an open-once transfer, by writing to it. The reported free space cannot be trusted, as our test showed. If it does not fit, the page says so while nothing is lost yet: "This is too large for this browser window. Open it in the Ember app, or in a normal window."

### 6.3 Limits that stay

- Phone browsers may stop a page in the background. The page asks the phone to keep the screen on and says "Keep this page open".
- Saving makes a second copy, so twice the size is needed for a moment.
- Decrypted content is briefly in the browser's storage. It is removed after saving, at the next visit, and after expiry if the page is opened again. A closed page cannot clean up.
- A browser cannot offer real background downloads everywhere: only Chromium-based browsers have that interface.

## 7. Open once and expiry

### 7.1 The problem in numbers

| Size | 2 Mbit/s | 5 Mbit/s | 10 Mbit/s | 25 Mbit/s |
|---|---|---|---|---|
| 50 MB | 3 min | 1 min | under 1 min | under 1 min |
| 250 MB | **17 min** | 7 min | 3 min | 1 min |
| 1 GB | **67 min** | **27 min** | **13 min** | 5 min |
| 2 GB | **133 min** | **53 min** | **27 min** | **11 min** |

Bold: longer than today's 10 minutes. At 2 Mbit/s, 1 GB also misses the one-hour upload limit.

Recent reports put the typical mobile upload in India between about 10 and 15 Mbit/s ([1](https://myspeedcheck.in/average-internet-speed-in-india), [2](https://vlsipedia.com/slow-internet-in-india-in-2026-network-outages-the-internet-health-crisis-and-why-consumers-are-paying-for-connectivity-that-often-fails-them/)). They are second-hand and disagree. Half of all people have less.

### 7.2 Proposal: the window follows progress

```mermaid
stateDiagram-v2
  [*] --> Uploading
  Uploading --> Uploading: new part arrives, 60 more minutes
  Uploading --> Ready: complete
  Uploading --> Ended: 60 minutes without progress
  Ready --> Opening: first person starts, gets the only token
  Opening --> Opening: a new part is fetched, 30 more minutes
  Opening --> Ended: finished, reported opened
  Opening --> Ended: 30 minutes without progress
  Ready --> Ended: sender cancels
  Opening --> Ended: sender cancels
  Ready --> Ended: time limit
  Opening --> Ended: time limit
```

- **Only progress counts.** The window is renewed when a part is fetched that lies beyond the furthest one so far. Fetching the same part again does nothing, so nobody can hold a transfer open by repeating a request.
- **30 minutes without progress** end it for transfers above 50 MB. Up to 50 MB it stays at 10 minutes.
- **Uploading:** 60 minutes without progress instead of 60 minutes in total.

### 7.3 What does not change

| Promise | Still true? |
|---|---|
| Only one person can open it | Yes. One token, never given out twice |
| Gone after opening | Yes |
| Never longer than 12 hours after creation | **Yes. Nothing extends this**, neither an upload nor a download in progress |
| The sender can cancel until an opening is reported | Yes, also during a download |
| Unfinished openings are deleted | Yes, after 30 minutes without progress instead of 10 minutes in total |

**What becomes weaker, honestly:** a transfer that someone has started can stay on the relay longer than 10 minutes, up to its time limit. The relay also has to remember how far the download got. That number is deleted with the transfer and never shown to the sender, because it says something about the recipient's connection.

### 7.4 Close to the end

- The chosen time starts when the upload is complete, but never goes beyond 12 hours after creation. "1 hour" then means one hour for the recipient.
- Before opening, Ember compares size and time left: "18 minutes left. This may take about 25 at your speed."
- Large transfers get a sensible shortest time, for example 3 hours for 1 GB.

## 8. Security and privacy

| Topic | Effect | What to do |
|---|---|---|
| Encryption | unchanged up to 1 GB | - |
| Limit above 1 GiB | receivers accept more | specification change, reviewer |
| Key on the phone's disk | new | Keystore, deletion, reviewer |
| Relay's log | links sender and recipient at large sizes | one line for starting and one for finishing instead of one per part. Needs the lawyer's view on log duties |
| Exact size visible to the relay | large sizes are nearly unique, so size alone can link two events | rounding sizes up by a few percent would help. It changes the padding rule: **a question for the reviewer** |
| A storage provider, if used | sees both addresses fetching the same encrypted object, never the content | name it in the privacy policy. Prefer the provider that already runs the server |
| Metadata in videos | places and device names are sent along | a cleaner for MP4 and MOV, and a clear warning until then |
| Longer openings | encrypted content stays longer | section 7.3 |

**Abuse prevention, before raising the limit:**

1. A cap on everything stored, with a friendly "Ember is full right now".
2. A cap on what one address has stored *at the same time*, instead of units per 15 minutes.
3. Large transfers open once, or at most five times. Not unlimited.
4. A download allowance per transfer: its size times the openings, plus 20%.
5. More proof of work for larger sizes.
6. An alarm and an automatic stop at a monthly budget that you set.

## 9. What it costs

**Assumptions, all mine:** 1.1 downloads per transfer, 4 hours on the relay on average, busiest moment 2.5 times the average, one small server for control. Before tax: add 18% GST. $1 = ₹92.9. Change them in [`large-files/cost_model.py`](large-files/cost_model.py).

### 9.1 How much data

| Transfers a day | 50 MB | 250 MB | 500 MB | 1 GB |
|---|---|---|---|---|
| 100 | 0.2 TB | 0.8 TB | 1.7 TB | 3.3 TB |
| 1,000 | 1.7 TB | 8.2 TB | 16.5 TB | 33 TB |
| 10,000 | 16.5 TB | 82.5 TB | 165 TB | 330 TB |

Sent out per month. **Storage hardly matters**, because transfers are deleted so quickly: 10,000 a day of 1 GB is only about 1.7 TB on disk. Outgoing data decides the bill.

### 9.2 Per month, in USD

| | One server, Bangalore | Spaces, Bangalore | R2 with Worker | Backblaze B2 | S3, Mumbai | E2E, India | Hetzner, EU |
|---|---|---|---|---|---|---|---|
| **100 a day**, 50 MB | $24 | $29 | $29 | $26 | $31 | $49 | $107 |
| 250 MB | $24 | $29 | $29 | $32 | $104 | $70 | $107 |
| 500 MB | $24 | $35 | $29 | $40 | $195 | $97 | $107 |
| 1 GB | $24 | $52 | $30 | $57 | $377 | $150 | $107 |
| **1,000 a day**, 50 MB | $24 | $35 | $29 | $40 | $195 | $97 | $107 |
| 250 MB | $74 | $101 | $31 | $106 | $924 | $310 | $107 |
| 500 MB | $170 | $184 | $41 | $187 | $1,685 | $576 | $107 |
| 1 GB | $362 | $349 | $65 | $350 | $3,105 | $1,114 | $107 |
| **10,000 a day**, 50 MB | $170 | $184 | $41 | $187 | $1,685 | $576 | $107 |
| 250 MB | $938 | $847 | $136 | $839 | $7,274 | $2,729 | $107 |
| 500 MB | not one server | $1,680 | $255 | $1,655 | $14,106 | $5,421 | $215 |
| 1 GB | not one server | $3,347 | $493 | $3,286 | $27,487 | $10,806 | $322 |

### 9.3 Per month, in INR

| | One server, Bangalore | Spaces, Bangalore | R2 with Worker | Backblaze B2 | S3, Mumbai | E2E, India | Hetzner, EU |
|---|---|---|---|---|---|---|---|
| **100 a day**, 50 MB | ₹2,200 | ₹2,700 | ₹2,700 | ₹2,400 | ₹2,900 | ₹4,500 | ₹10,000 |
| 250 MB | ₹2,200 | ₹2,700 | ₹2,700 | ₹3,000 | ₹9,700 | ₹6,500 | ₹10,000 |
| 500 MB | ₹2,200 | ₹3,300 | ₹2,700 | ₹3,700 | ₹18,100 | ₹9,000 | ₹10,000 |
| 1 GB | ₹2,200 | ₹4,800 | ₹2,700 | ₹5,300 | ₹35,100 | ₹13,900 | ₹10,000 |
| **1,000 a day**, 50 MB | ₹2,200 | ₹3,300 | ₹2,700 | ₹3,700 | ₹18,100 | ₹9,000 | ₹10,000 |
| 250 MB | ₹6,900 | ₹9,400 | ₹2,900 | ₹9,800 | ₹85,800 | ₹28,800 | ₹10,000 |
| 500 MB | ₹15,800 | ₹17,100 | ₹3,900 | ₹17,400 | ₹1,56,500 | ₹53,500 | ₹10,000 |
| 1 GB | ₹33,600 | ₹32,400 | ₹6,100 | ₹32,500 | ₹2,88,500 | ₹1,03,500 | ₹10,000 |
| **10,000 a day**, 50 MB | ₹15,800 | ₹17,100 | ₹3,900 | ₹17,400 | ₹1,56,500 | ₹53,500 | ₹10,000 |
| 250 MB | ₹87,200 | ₹78,700 | ₹12,700 | ₹78,000 | ₹6,75,700 | ₹2,53,500 | ₹10,000 |
| 500 MB | not one server | ₹1,56,100 | ₹23,700 | ₹1,53,700 | ₹13,10,500 | ₹5,03,600 | ₹19,900 |
| 1 GB | not one server | ₹3,10,900 | ₹45,800 | ₹3,05,200 | ₹25,53,500 | ₹10,03,800 | ₹29,900 |

### 9.4 What each option means

| Option | Good | Bad |
|---|---|---|
| **One server, Bangalore** (DigitalOcean) | In India. Today's relay runs on it as it is | One machine. If it fails, transfers are lost |
| **Spaces, Bangalore** (DigitalOcean) | In India, and no second company sees anything | Outgoing data costs $0.01 per GB |
| **R2 with a Worker** (Cloudflare) | Outgoing data is free, so an abused link costs almost nothing | A further company sees both addresses. No option to keep data in India. New code to write |
| **Hetzner** | One flat price up to about 110 TB a month per server | Germany or Finland: far away. Prices have to be watched |
| **Backblaze B2** | Requests are free | Its "free downloads" depend on what is *stored*, which is almost nothing here. The published price is for the United States |
| **E2E Networks** | Indian company, invoices in rupees with GST | ₹3 per GB, and storage is billed on the month's busiest moment |
| **Amazon S3, Mumbai** | Very reliable | By far the most expensive here, because of outgoing data |
| **Wasabi** | - | **Unsuitable.** Everything is billed for 90 days, even if deleted after an hour |

Two traps in the details:

- **One stored object per 1 MB part is expensive.** On R2, 10,000 transfers of 1 GB a day would cost $1,753 instead of $493. Parts have to be stored in groups of 8 MB.
- **Open links multiply the bill.** One 2 GB link downloaded 1,000 times costs $219 on S3, ₹6,000 on E2E, $20 on Spaces and about $1 on R2.

### 9.5 People cost more than servers

These are my guesses, not quotes:

| Transfers a day | Operations and abuse reports |
|---|---|
| 100 | a few hours a month |
| 1,000 | some hours every week |
| 10,000 | someone reachable day and night |

Our legal notes list deadlines of 2 to 3 hours for certain takedown orders. At 10,000 transfers a day, paying even one person is likely to cost more than the cheaper options above. **Ember has no income today.** The limit should grow with an answer to who pays.

### 9.6 Recommendation for hosting

1. **Start with one server in Bangalore.** It is enough for about 1,000 transfers a day of 250 MB, or 4 TB a month before extra charges. Nothing new has to be written.
2. **Prepare a part store behind the existing storage interface**, so that content can move without changing the app.
3. **Move content at about 10 TB a month.** Spaces if data must stay in India, R2 if cost matters more. The lawyer's answer decides.

### 9.7 Sources

Read on 28 December 2026.

| Price or rule | Source |
|---|---|
| R2: $0.0185 per GB-month from 1 January 2027 (was $0.015), $4.50 and $0.36 per million requests, outgoing data free | [Cloudflare, R2 pricing](https://developers.cloudflare.com/r2/pricing/) |
| R2: no jurisdiction for India | [Cloudflare, data location](https://developers.cloudflare.com/r2/reference/data-location/) |
| Workers: $5 a month, $0.30 per million requests | [Cloudflare, Workers pricing](https://developers.cloudflare.com/workers/platform/pricing/) |
| TURN: $0.05 per GB after 1,000 GB | [Cloudflare, TURN FAQ](https://developers.cloudflare.com/realtime/turn/faq/) |
| S3 Mumbai: $0.025 per GB-month, $0.005 and $0.0004 per 1,000 requests | [AWS price file, S3](https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AmazonS3/current/ap-south-1/index.json) |
| Data out of Mumbai: $0.1093, then $0.085, $0.082, $0.080 per GB | [AWS price file, data transfer](https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AWSDataTransfer/current/ap-south-1/index.json) |
| Server: $24 with 4 GB of memory and 4,000 GiB out | [DigitalOcean Droplets](https://www.digitalocean.com/pricing/droplets) |
| $0.01 per GiB beyond that, incoming free | [DigitalOcean bandwidth](https://docs.digitalocean.com/platform/billing/bandwidth/) |
| Spaces: $5 with 250 GiB and 1,024 GiB out, $0.02 per GiB. Bangalore available | [Pricing](https://docs.digitalocean.com/products/spaces/details/pricing/), [regions](https://docs.digitalocean.com/products/spaces/details/availability/) |
| Extra disk: $0.10 per GiB-month | [DigitalOcean Volumes](https://docs.digitalocean.com/products/volumes/details/pricing/) |
| E2E: ₹3,422 a month (C3.8GB), storage ₹625 up to 250 GB then ₹2.50 per GB on the peak, transfer ₹3 per GB, without GST | [E2E Networks pricing](https://www.e2enetworks.com/pricing) |
| B2: $6.95 per TB-month, free downloads up to 3 times the stored amount, then $0.01 per GB | [Backblaze B2](https://www.backblaze.com/cloud-storage/pricing) |
| Wasabi: 90 days minimum | [Wasabi FAQ](https://wasabi.com/pricing/faq) |
| Hetzner AX42: €99 plus €1.70 for the address, 1 Gbit/s, unlimited traffic | [Servers](https://www.hetzner.com/dedicated-rootserver/matrix-ax/), [traffic](https://docs.hetzner.com/robot/general/traffic/) |
| OVH: traffic included, except in Mumbai, Singapore and Sydney | [OVHcloud prices](https://www.ovhcloud.com/en-in/public-cloud/prices/) |

| Exchange rates: ₹92.9 per dollar, about ₹99 per euro | [rupee per dollar](https://waverate.app/rates/usd-to-inr), [per euro](https://bestexchangerates.com/rates/eur-to-inr?amount=1&side=ccy1). Not official fixings |
| Android: transfer jobs, 6-hour limit, restart | [transfer jobs](https://developer.android.com/develop/background-work/background-tasks/uidt), [time limit](https://developer.android.com/develop/background-work/services/fgs/timeout), [Android 15](https://developer.android.com/about/versions/15/behavior-changes-15) |
| Google Play: declaration and video | [Play Console help](https://support.google.com/googleplay/android-developer/answer/13392821) |
| Browser storage and versions | [MDN, quotas](https://developer.mozilla.org/en-US/docs/Web/API/Storage_API/Storage_quotas_and_eviction_criteria), [MDN compatibility data](https://github.com/mdn/browser-compat-data), [WebKit](https://webkit.org/blog/14403/updates-to-storage-policy/), [Chromium, blobs](https://chromium.googlesource.com/chromium/src/+/HEAD/storage/browser/blob/README.md) |

**Not compared:** Akamai, Vultr, Utho and Oracle refused automated reading. Yotta and CtrlS could not be reached. OVH's price per GB in Mumbai was not on the page. Ask E2E and Utho for a quote before deciding against Indian companies: list prices are often negotiable.

## 10. Direct transfers between devices

**A later option, not part of this phase.**

| | |
|---|---|
| Good for | two people in the same room, or both online with good connections |
| Both must be online | the whole time, with Ember open. An ordinary transfer needs neither |
| **Privacy** | **each side learns the other's network address.** Today only the relay sees it. This must be chosen by both, every time, and never be automatic |
| Reliability | many mobile networks do not allow direct connections. One supplier of such detours [reports](https://www.expressturn.com/blog/webrtc-calls-fail-on-mobile-networks) that 12 to 25% need one. I found no figures for India |
| Detour | must be an ordinary Ember transfer. A TURN server costs $0.05 per GB, **more than our own relay** |
| Money saved | little, because the relay is cheap when it is set up well |
| Dependencies | the usual Android library for this is made by Google. That needs your decision under the repository's rules |
| Security | the first contact needs the same check of identity as Receive, so it waits for C3 and its review |

**Recommendation:** leave it. If it comes, begin with devices on the same Wi-Fi, where it is fastest and exposes the least.

## 11. Existing technical debt

| Item | Plan | Waits for review? |
|---|---|---|
| **Browser and core disagree about malformed transfers** | Create shared test cases from the core. Let the browser refuse what the core refuses. No genuine Ember transfer is affected | The rule in the specification: yes. Test cases: no |
| **Firefox and Safari** | Firefox and WebKitGTK can now run in our tests, and today's page passed a first try in both. Add them to the automatic checks. Safari needs a real iPhone and Mac | No |
| **Pictures compressed several times** | Detect likely cases (WebP, HEIC, sizes and tables typical of messengers). Warn: "This picture was compressed before. Cover generously." Grow covers more. Measure on real samples how often this is wrong | No |
| **Missed codes** | Add Aztec to the browser and improve Data Matrix on Android. Never say "no codes found", only "Ember found none. Look yourself." | No |
| **Android regression** | Run the whole suite again on Android 11, 12 and a current version with the final build, then on real phones | No |

## 12. Testing

| Area | What has to pass |
|---|---|
| Sizes | 0, 1 byte, 50 MB, 250 MB, 1 GB, each limit plus and minus one byte |
| Memory | app below 160 MB, relay below 64 MB, at every size |
| Interruptions | at random moments, 100 times: app killed, phone restarted, network switched, flight mode, relay restarted. The result is identical or cleanly ended, never damaged |
| Never encrypt twice | after every interruption, each part number has exactly one ciphertext |
| Open once | two devices at the same instant. A slow reader. A reader that repeats old parts. One that stops |
| Time limits | finishing at the last second, cancelling during a download |
| Full storage | on the phone, in the browser and on the relay |
| Cleaning up | no key, part or readable content remains after finishing, cancelling, expiry or uninstalling |
| Logs | sender and recipient cannot be linked by counting lines |
| Networks | 0.5, 2 and 10 Mbit/s, with 300 ms delay and 2% loss |
| Real phones | at least three makers common in India, one with 64 GB and 4 GB of memory |
| Browsers | Chrome, Firefox, Safari, on computers and phones, normal and private windows |

## 13. Roadmap

```mermaid
flowchart TD
  A[3B Safe relay<br/>logs, disk, budget] --> B[3C Time limits<br/>that follow progress]
  A --> D[3D Android<br/>encrypted parts, background]
  B --> D
  B --> W[3E Browser<br/>file storage, Firefox]
  D --> L1{{Release 250 MB}}
  W --> L1
  L1 --> P[3F Real phones,<br/>part store]
  P --> L2{{Release 1 GB}}
  L2 --> G[Reviewer agrees to<br/>limit above 1 GiB]
  G --> L3{{Decide on 2 GB}}
  K[Reviewer: key on disk] --> L1
```

| Phase | Content | Size | My working time | Needs people outside |
|---|---|---|---|---|
| **3B** | One log line per transfer, disk and download caps, atomic files, budget alarm, one place for limits | medium | 3 to 4 h | lawyer: logs |
| **3C** | Windows that follow progress, time counted from completion, texts, receipts | small | 2 to 3 h | - |
| **3D** | Encrypted parts on disk, two-pass receive, transfer jobs, notifications, pause, restart, Wi-Fi only, video metadata | **large** | 8 to 12 h | **reviewer: key on disk** |
| **3E** | Private file storage, checks before opening, reload, Firefox and WebKit in automatic tests, same rules as the core | medium | 4 to 5 h | someone with an iPhone and a Mac |
| **3F** | Part store for Spaces or R2, load tests, real phones | medium | 4 to 6 h | hosting account, phones, testers |
| **3G** | Above 1 GiB: specification, test vectors | small | 1 to 2 h | **reviewer** |

The hours are for me, judged by the last milestones here, most of it waiting for slow emulators. **What takes calendar time is outside:** the reviewer, the lawyer, real phones and testers. I cannot estimate those.

**"Release" means switched on in test builds.** Everything that has to be reviewed before the public can use Ember stays as it is. If the review of the stored key takes long, 250 MB can be tested without recovery after a restart: background transfers work without storing the key.

**Conditions for 2 GB:**

1. On three real phones, 95 of 100 transfers of 1 GB finish in the background on mobile data.
2. The reviewer has agreed to the higher limit.
3. People actually run into the 1 GB limit.
4. The monthly budget and who pays it are settled.

## 14. What can start without the Receive review

| Can start now | Must wait |
|---|---|
| 3B relay safety | C3 and C4, and everything about Receive |
| 3C time limits | Any limit above 1 GiB |
| 3E browser storage and Firefox | A new padding rule |
| Test cases for malformed transfers | The final wording of what receivers must refuse |
| Metadata in videos | Releasing the stored key (it can be built behind a switch) |
| Warnings for compressed pictures, code finder | Direct transfers |
| Android regression | |

The key on disk is a small, separate question. It can go to the reviewer together with the Receive package.

## 15. Decisions for you

| # | Decision | My recommendation |
|---|---|---|
| 1 | Target | Build for 2 GB, release 250 MB then 1 GB. No 5 to 10 GB |
| 2 | Opening window | 30 minutes without progress above 50 MB. 12 hours stay absolute |
| 3 | When the chosen time starts | At the end of the upload, never beyond 12 hours after creation |
| 4 | Large transfers opened more than once | At most five openings above 250 MB |
| 5 | Where to begin | One server in Bangalore |
| 6 | Must content stay in India? | Ask the lawyer. It decides between Spaces and R2 |
| 7 | Monthly budget for the automatic stop | Your number. About ₹5,000 is enough to begin |
| 8 | First step | 3B. It is worth doing at 50 MB too |
