# ADR 0009: Several files in one drop

- Status: accepted for Phase 2A
- Date: 2026-12-28

## Context

A transfer may hold up to 20 files within the existing 50 MiB limit. Android, the browser page and the CLI must all read it. Links that are already in use, and clients that are not updated yet, must keep working. No new cryptography may be introduced without review.

## Decision

The files are put into an uncompressed ZIP archive, and that archive is sent as one ordinary file drop. The encrypted metadata gains two optional fields, `bundle` and `files`. Ember writes one exact form of ZIP and accepts only that form (protocol specification, section 4.4).

## Why

- **Nothing changes in the encryption.** The archive is content like any other. The relay cannot tell how many files a drop holds.
- **Older clients still work.** They ignore the new fields and save a `.zip`. With a new `kind` they would have refused the drop, and for a drop that opens once they would already have used up its only opening.
- **One opening, one receipt, one cancellation.** A drop per file would have needed several links or a new index object, and would have made "opened" ambiguous.
- **ZIP's known dangers do not apply.** Readers do not interpret the archive. They rebuild its structure and compare, so paths, compression bombs, hidden entries and contradictory headers cannot occur.

## Consequences

- A bundle succeeds or fails as a whole. A receiver never shows some of the files of a damaged drop.
- The archive adds about 80 bytes and twice the name for each file. These count towards the limit.
- Files are contiguous and uncompressed, so larger transfers can stream later. More than 1 GiB needs a new layout version.

## Alternatives considered

- **Our own container.** Slightly smaller, but useless to older clients and one more format to review.
- **A new `kind`.** Clean, but breaks older clients after they have claimed the drop.
- **One drop per file.** Tells the relay how many files there are, and splits receipts.
