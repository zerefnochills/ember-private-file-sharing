# Checking exported copies

Looks at copies from Cover and Stamp without using any of Ember's code. Pairs of pictures differ only in a made-up number, which is then covered. If the two copies are the same file, nothing about the number is left in them. It also looks for metadata, embedded pictures, bytes after the end, and covers that are not solid.

Needs Python with Pillow and numpy.

```bash
python3 tools/cover-check/cover_check.py make /tmp/cases
```

Browser:

```bash
EMBER_COVER_CASES=/tmp/cases EMBER_COVER_OUT=/tmp/web npm --prefix web-receiver run test:prepare
```

Android, without a device:

```bash
EMBER_COVER_CASES=/tmp/cases EMBER_COVER_OUT=/tmp/android bash android/gradlew -p android :app:testDebugUnitTest --tests '*ImagePreparerTest'
```

Then:

```bash
python3 tools/cover-check/cover_check.py verify /tmp/cases /tmp/web /tmp/android
```

On a device, `CoverExportInstrumentedTest` writes copies when it gets the argument `cover_cases` with a folder on the device.

**What this cannot show:** traces that were already in the original before Ember saw it. If a photo was compressed, changed and compressed again by another app, blocks of the first compression no longer line up, and faint traces can reach a few pixels further. WebP and HEIC predict blocks from their neighbours, which can carry such traces as well.
