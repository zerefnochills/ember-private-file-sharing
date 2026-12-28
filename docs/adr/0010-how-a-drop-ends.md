# ADR 0010: A drop ends once, and shared networks get a fair allowance

- Status: accepted for the working branch, privacy text waiting for the owner and the lawyer
- Date: 2026-12-28
- Deciders: owner (Phase 2C, milestone C1)

## Context

1. Cancelling did not wait for an opening that was finishing. In a test, both sides were told that they had succeeded, and the receipt could say "cancelled" about a drop that had been reported as opened. Expiry, the cleanup job and removal by the operator could also replace an earlier reason.
2. A repeated "upload complete" could write an old record back and forget a claim, so a drop that opens once could be claimed twice.
3. All creation from one address shared 60 tries in 15 minutes, for every kind of request. A shop's Wi-Fi or a mobile network counts as one address, and a refusal could last 15 minutes.
4. The browser could keep `app.js` for an hour while the page was always new.

## Decision

- `server/src/ending.rs` is the only place where a drop ends. It needs `claim_lock`. The first reason is written before the content is deleted, and is never replaced.
- The deletion record gains one field, `opening_started`. A receipt shows it, to the sender only, when a drop was cancelled, removed or expired after someone had claimed it. Reason: the sender must learn that the recipient may have part or all of it.
- Limits refill continuously, are separate for uploads, mailboxes, reports and admin attempts, and are charged by size for uploads: 1 to 5 units, 300 units in 15 minutes. An address can still start at most 60 full-size uploads at once, as before, and 300 small ones. Only valid upload requests are charged.
- Page assets live under `/assets/<version>/`, where the version is made from their content. Other versions answer 404. The page carries integrity values. Browsers keep the files for one hour, as before. A longer time was tried and dropped: a damaged copy would then survive reloading the page.

## Consequences

- The relay keeps one more yes-or-no value per ended drop, for as long as the reason: one hour after the time limit, or up to 12 hours for removals of unknown drops. The privacy policy and `privacy-and-logging.md` say so.
- One lock covers all endings on a relay. A relay with several servers needs an atomic operation in its shared storage instead (already noted in protocol spec section 7).
- `--rate-limit` now counts units, with 300 as the default.
- Someone behind the same address can still use up the shared allowance with valid requests. Proof of work makes that cost something. The wait is then seconds.
- Tests: `server/tests/ending_tests.rs`, `server/src/rate_limit.rs`, `server/tests/review_fixes.rs`, `web-receiver/e2e/browser-test.js`.
