# Large files in the browser

Status: measured on 28 December 2026. **The limit stays at 50 MB.** The memory change below is in place. The Rust core in the browser is an experiment and is not shipped.

## 1. What a 50 MB transfer cost, and costs now

Peak above the page before opening, in Chromium on Linux. Two runs each, within 5%.

| | Page before | Page now | Whole browser before | Whole browser now |
|---|---|---|---|---|
| One file, 50 MB | 415 to 420 MB | 99 MB | 415 to 420 MB | 142 to 145 MB |
| Five files, 49.5 MB | 353 to 368 MB | 107 MB | 378 to 390 MB | 194 to 196 MB |

The time is the same for one file (0.9 s). Several files take longer (1.35 s instead of 1.0 s), because the checksums now read the content back piece by piece.

**Why it was so much.** The page kept every encrypted part, joined them, collected the decrypted chunks, joined those, cut off the padding into another copy, and made the file to save from that.

**What changed.** Each part is decrypted as it arrives and handed to the browser's storage for files (a `Blob`) at once. The page holds one encrypted part at a time. The files of a bundle are sections of the same content, not copies.

**What did not change.** The format, the keys and the order of the checks. Nothing is shown, saved or reported as opened before the `FINAL` message has been verified. New tests cut transfers into awkward pieces and damage them in the middle.

One rule was missing and has been added: sizes above 1 GiB are refused (specification 4.3, rule 4).

## 2. The Rust core in the browser

The core runs unchanged. Code: `experiments/browser-core`.

| | Rust core | libsodium, today |
|---|---|---|
| All vectors | pass | pass |
| Opening 49 MB | 275 ms | 175 ms |
| Sealing 49 MB | 338 ms | not used |
| Passphrase, 64 MB | 196 ms | 189 ms |
| Its memory after 49 MB | 6.6 MB | 4.0 MB |
| Download, compressed | 87 KB | 197 KB for the whole page script, most of it libsodium |

Speed is no obstacle: the network is far slower than either.

**The strongest reason for it is agreement.** Given transfers that no Ember sender makes, but that someone who knows the key could make, the two do not always agree:

| Transfer | Rust core | Browser |
|---|---|---|
| The metadata is the last message | refuses | opens |
| Last chunk shorter than 4096 bytes | refuses | opens |
| A whole extra chunk of padding | refuses | opens |
| A message tag the format does not use | refuses | opens |
| Unknown metadata version | refuses | opens |
| Unknown kind of content | refuses | opens |
| More padding than the format has, within one chunk | opens | opens |

None of these lets anyone read or change someone else's transfer: they need the key. They do mean that the same link can work on one device and not on another. **For the reviewer:** should section 4.3 of the specification require all of these refusals? The browser has been left as it is until that is decided. One shared core would end the question.

**Still open before it could ship:** specialist review, a small safe interface in place of the experiment's raw one, a reproducible build, and `'wasm-unsafe-eval'` in the content policy (libsodium needs it already).

## 3. What stands in the way of gigabytes

In order of weight. None of it is solved by using less memory.

1. **Checking comes before saving, so all of it has to be kept somewhere.** Only the last message proves that nothing is missing. Streaming straight into the downloads folder would hand out content before that. The content must wait in the browser first.
2. **That storage differs between browsers.** A `Blob` lives in memory, and each browser moves large ones to disk by its own rules. In our test on a computer Chromium wrote none of 400 MB to disk. On Android it does so early: its own documentation limits this memory to a hundredth of the phone's, about 40 MB on a phone with 4 GB. So readable content can already reach the browser's storage today. On a phone, a page that holds a gigabyte is likely to be closed. The alternative is the browser's private file system, which needs up to twice the space while saving, puts readable content on disk, and has to be cleaned up after a crash.
3. **Ten minutes to finish.** A transfer that opens once is deleted ten minutes after someone starts. 50 MB needs 0.7 Mbit/s; 1 GB needs 14 Mbit/s without a break. The window would have to grow while parts are being fetched, which changes what the relay promises to the sender.
4. **Closing or reloading the page loses everything.** A transfer that opens once is then gone. Going on after a reload means keeping the claim and the key in the browser's storage. Today neither is ever stored.
5. **Limits in the format.** Receivers refuse more than 1 GiB. The bundle's ZIP form ends at 4 GiB.
6. **One request for each MB.** A gigabyte is about 1,000 requests, to be weighed against the relay's request limits.
7. **A passphrase keeps its memory.** WebAssembly memory grows and never shrinks, so the 64 MB (up to 256 MB) stay until the page closes. Doing it in a worker that is then closed would return them.
8. **The relay.** Storage, bandwidth and abuse grow with the limit. That is a decision about running costs, not about browsers.

## 4. Recommendation

- Keep 50 MB. With the lower memory use, 100 to 200 MB looks reachable on ordinary computers. Real phones have to be measured first, above all Safari on an iPhone.
- Decide on item 3 before anything larger, because it changes a promise.
- For gigabytes, have people use the app. The browser stays for ordinary files.

## 5. Not measured

These figures are from Chromium on Linux. Since then the page has also opened transfers in Firefox 162 and WebKitGTK 2.52 on Linux. Safari and every real phone are untested. Tests with 1 GB, also in private windows: [phase-3a-large-files.md](phase-3a-large-files.md), section 2. The figures count memory the processes really used, not what the browser had reserved.
