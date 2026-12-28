# Ember Handoff Log

This document tracks current progress and handoffs. See `docs/EMBER_BUILD_GUIDE.md` section 9 for the dated history.

## CURRENT STATE

- 2026-12-28: Phase 3A (large files) is a proposal only: `docs/design/phase-3a-large-files.md`. **Nothing is implemented and the limit is still 50 MB.** Wait for the owner's decisions in section 15. C3 and C4 stay on hold, the security branch is not merged.
- 2026-12-28: The Receive demo (simulated, both sides), Phase 2D (Cover and Stamp) and the browser memory work are done on `claude/ember-v1`. Receive has no real code, `ASK_FOR_FILES` is off, Cover and Stamp is off in releases. **Stop here until the owner has reviewed.** C3 and C4 wait for the protocol review. The security branch is not merged.
- 2026-12-28: Phase 2C milestones C1 (existing issues) and C2 (specification and review package) are done on `claude/ember-v1`. Receive is not built. **Stop here until the owner has reviewed.** Then see section 14.3 of the design for work that does not need the outside review.
- 2026-12-28: Phase 2A and 2B approved. The Phase 2C design (Receive, match code) is in `docs/design/phase-2c-receive.md`, waiting for the owner. **Do not write 2C code before gate G1.** Receipt wording now says "reported opened".
- 2026-12-28: Phase 2A (several files, resume) and 2B (live receipts, local previews with automatic removal) are on `claude/ember-v1`. See the dated entry in the build guide. Waiting for the owner to review before Phase 2C.
- 2026-12-27: Ember v1 Phase 0 and the Phase 1 interface are on branch `claude/ember-v1` (see the dated entry in the build guide). Phase 1.5 (refinement and emulator run) is done as well. Waiting for the owner to review it before any backend work. Several flows are demo only and are listed there.
- Scope: UI Redesign & Hindi removal. Hindi dropped by owner decision, 22 Nov 2026.
- Branch: `ui-redesign`, branched from `origin/main` at `93a683b`.
- Previous scope: M11 Android finish: legal acceptance, languages, accessibility, privacy/network verification, low-end device checks, and expiry timer integration.
- Branch: `android-m11-finish`, branched from updated `main` at `3734b32`, then merged the Android thread implementation from `android-m11-threads`.
- Done before this branch: Rust/Kotlin thread bindings, relay client, Compose thread screen, v3 vector test, two-session real-relay instrumentation, and A-5 server expiry API. M10 physical camera and SAF gaps remain open independently. The web receiver (A-4) was fixed on 2026-12-27 on branch `claude/web-receiver-fix`; only the re-run of `android/scripts/m10-android-to-cli.py` on an emulator is left.
- M11 implementation status: legal acceptance, English/Hindi app locale, accessibility checks, explicit report confirmation, server expiry countdown/auto-close, dependency checks, and low-end/API34 runs are implemented and verified. M11 remains open for live-relay network proof and owner manual checks below.
- Latest Android gate (2026-11-19): `scripts/check-android.sh` passed on `EmberM9_API34` (API 34): 15 Rust binding tests and 24 instrumentation tests, 0 failures and 0 skipped; lint, dependency scan, all three native ABIs, debug/R8 release builds, and APK split checks passed.
- Device checks: `EmberM11_API26_LowRAM` (API 26, 768 MiB RAM, 2 configured cores) installed and launched the debug APK with StrictMode enabled and no main-thread network violation or crash. Idle app PSS was 47,200 KiB. An x86_64 R8 release APK was signed with the local debug test key, installed, and launched on API 34.
- Open: `android/scripts/check-network-allowlist.sh` and its temporary instrumentation test are ready, but need a real HTTPS Ember relay hostname. The configured default remains `links.ember.invalid`; the owner did not have the live hostname available. The API 34 thread test uses the actual local `ember-server` router, not a deployed relay.
- OWNER MANUAL CHECKS (physical phone required): (1) Camera: install debug APK; open Receive > Scan QR code; grant camera permission; scan a valid Ember drop QR; verify link details, enter passphrase if requested, open and verify decrypted content. Record phone model and Android version. (2) SAF: choose a real file from Send > Choose file; verify name/size, send; receive the file drop; select Save and choose a location/name in the system picker; compare saved bytes with the original. Record phone model and Android version.
- Exact next step: set the real relay host in `EMBER_RELAY_HOST` and rerun `android/scripts/check-network-allowlist.sh`; then complete these owner checks: (1) physical camera scan steps in the dated guide entry; (2) physical SAF picker/save steps there; (3) enable TalkBack, open the report and burn confirmation dialogs, swipe through title, message/fields, Cancel, then Confirm, and verify focus stays in the dialog until dismissal and returns to the launch control. Keep M11 unchecked and do not update README status until all acceptance lines are closed.
## Project status

- Status: M0 through M10 integration gates and M12 are complete; M10 acceptance gaps above remain open. M11 is partial with the explicit open items listed above. Core streaming engine (Request A-1) is complete.
- Latest backend work: O3 access-log persistence, O4 encrypted reports, O5 isolated admin listener, O8 test-hook feature gate, O10 banned-word alignment, plus explicit versions for workspace path dependencies.
- Cross-agent status: Request A-1 is documented in `docs/cross-agent-requests.md` and `core/README.md`.
