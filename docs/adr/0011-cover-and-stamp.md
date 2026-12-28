# ADR 0011: Cover and Stamp make a new picture, and covers reach further than drawn

- Status: accepted for the working branch. Off in release builds until reviewed (`Features.COVER_AND_STAMP`)
- Date: 2026-12-28
- Deciders: owner (Phase 2D)

## Context

People cover a number on a card before they send it. A cover is only worth something when the exported file holds nothing of what was below it. Tests showed that a tight cover did not achieve that: JPEG stores colour in blocks of 16 pixels, so in our cases 700 to 2,900 pixels *beside* the cover still depended on the covered text.

## Decision

- The original is only read. The result is a new picture, drawn from pixels and written as a new JPEG of at most 2,400 pixels on the long side. No metadata is copied, and the colour profile that Android adds is taken out.
- A cover is solid black. When it is drawn, it grows to whole 16-pixel blocks plus 2 pixels, in the original's own block grid.
- The stamp is drawn into the picture: purpose, date, place, size, angle, strength, once or repeated.
- Undo and redo work on lists of covers and stamps, never on pixels.
- Before a picture is used, the device looks for QR codes and barcodes that are still visible. Going on needs a separate "yes". Android uses the ZXing library it already had. The browser has its own small finder of code-like patterns, which does not read codes.
- PDFs cannot be covered. Text can stay in a PDF below a black box, so this stays off until there is a safe way.

## Checked independently

`tools/cover-check` shares no code with Ember. It makes 18 pairs of pictures that differ only in a covered number: turned in all eight ways, small, 48 megapixels, strongly compressed, progressive, grey, wide, and with transparency. The two copies of a pair have to be the same file, byte for byte. It also looks for metadata, bytes after the end, and covers that are not solid.

## Limits

- **Traces from before Ember.** If another app compressed, changed and compressed the photo again, or it was a WebP or HEIC file, faint traces can reach further than the cover grows. The app cannot know this. Covering generously helps, and the app says that a cover is painted a little larger.
- **The rest of the picture still speaks.** A number can appear twice, in a code, a reflection or small print. Only the person can see that.
- **Codes can be missed.** Data Matrix is not found reliably on Android, and Aztec codes are not found in the browser. The warning helps and is no guarantee.
- A stamp makes reuse harder. It does not prevent it, and can be edited out.

## Before it is turned on in releases

Someone other than the author reviews the export on both platforms and runs the check on real phones, with photos from several cameras.
