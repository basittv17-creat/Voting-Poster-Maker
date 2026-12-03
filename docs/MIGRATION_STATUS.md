# Migration status

The native editor is a development checkpoint in [draft PR #1](https://github.com/basittv17-creat/Voting-Poster-Maker/pull/1). The authorized baseline is `d9852d82baf5a2f415aacec26137b5c2fa6df90a`. The existing Capacitor app and release workflow still build from `main`. Native code is in `native-android/`.

## Play candidate preparation — 3 December 2026

The native candidate is versionName **10.4** / versionCode **14** and retains the existing application ID, target API 36 and min API 24. Home now exposes an in-app Privacy Policy page, and the public HTML policy has been expanded to describe local photo/design storage, on-device processing, user-initiated exports/sharing and the current no-network/no-ads/no-analytics behavior. The dock UI test helper now uses real screen-coordinate touches rather than Accessibility ACTION_CLICK for Compose controls. CI checks 16 KB ZIP and 64-bit ELF alignment; the signed workflow also checks target API, package identity, version ordering, signing lineage and unexpected permissions.

Play Console account/listing forms and the highest versionCode already used in Play Console cannot be read or completed from this repository. Complete the owner checklist in `PLAY_CONSOLE_KOTLIN_INTERNAL_TEST.md`; internal testing, real-device QA, full legacy parity and signed upgrade verification remain required before production or merge.

| Phase | Current checkpoint |
| --- | --- |
| Audit and foundation | Source inventory and parity matrix recorded. Kotlin, Material 3 Compose, Room, DataStore and native rendering are in place. |
| Home, templates and editors | Both modes, bundled voting frames, editable slots, layer-scoped photo adjustments and basic tool panels implemented. |
| Background removal | Bundled model present in the APK. Per-layer preview, apply, cancel, restore and undo have implementation coverage. The engine workflow passed in airplane mode on an API 35 emulator for both modes. Interactive Photo Picker and toolbar QA remain open. |
| Background library and design tools | Solids, named gradients and imported backgrounds scope to the canvas or a photo. Initial VS styles, shapes, frames, stickers, text, font import, layer ordering, viewport controls and history are implemented. Broader artwork, styling and editor conveniences remain open. |
| Projects and export | Room stores editable drafts. Native PNG/JPEG renderer supports 1280, 1920 and 3840px long-edge presets, with gallery, document-picker and share routing. Device QA remains open. |
| Release | Development APK and an API 35 home-screen capture available. Production signing, signed upgrade and full feature parity verification are open. |

## Continue from this branch

1. Check out the draft PR head on a KVM-backed Android emulator or physical device. Use the successful build and instrumentation artifacts linked in `TEST_RESULTS.md` as the baseline.
2. Execute the remaining manual `TEST_PLAN.md` scenarios, starting with interactive Photo Picker and toolbar walkthroughs in airplane mode for both modes. Record per-step results and screenshots. Compare the original implementation on the same device, including crop gestures, framing, artwork and export.
3. Finish editor gaps including manual mask refinement, higher-resolution mask storage, background artwork categories, dedicated template management, additional photo effects (blur and sharpness), text letter spacing and curved text, grouping, multi-selection, smart alignment and richer VS artwork. Add targeted instrumentation and complete device QA for Urdu shaping, save/reopen, export and small screens.
4. Validate signing certificate lineage and the upgrade path. Keep the migration in draft until the acceptance criteria pass.

## Continuation from the Drive handoff

The five supplied mockups guided the dark toolbar and status bar treatment, panel dismissal and compact two-mode navigation checks. This change leaves the existing artwork catalogs and Capacitor release workflow in place.

The native CI build now assembles both APKs in one job. The emulator installs those exact artifacts and executes instrumentation directly, so its test phase needs no Maven resolution. Missing emulator access fails the device job. Navigation coverage exercises both modes and Back dismissal of the docked Export panel before leaving the editor. The airplane-mode engine test also exercises PNG and JPEG through both the share content provider and MediaStore.

Release signing review confirmed matching application IDs and an increased version code (10 to 11). The native build can opt in to release signing via a private properties file. A trusted production certificate or signed baseline and an authorized signing path are required to verify lineage and run the in-place upgrade. A debug install cannot establish production upgrade compatibility.

The earlier application CI at `3914410` passed the API 35 checks for independent A/B touch and drag, both editor entry points, panel Back navigation, offline segmentation and reopening, PNG/JPEG gallery output and mixed Urdu/English PNG export. Test results and artifacts are linked from `TEST_RESULTS.md`.

Before merge, complete interactive system Photo Picker replacement, pinch/rotate and undo/redo checks, the compact layout and font scale matrix, external share recipients, API 24–28 export, full legacy artwork and template parity, remaining editor features, and production signing with a signed in-place upgrade. The existing Capacitor release continues from `main`.

## Master Command continuation

My Designs now appears near the top of the home screen. Undo and Redo are next to the photo slots. Copy layer and Paste layer use an in-app clipboard for the current session and preserve independently editable layer IDs. The offline cutout preview can show the original or cutout before Apply without writing either preview to the project.

The navigation failure did not reproduce on the original APK retry. Failure screenshots and foreground diagnostics are now captured in CI. Release gates continue to include interactive Photo Picker replacement, full gesture and layout coverage, manual mask refinement, remaining artwork and advanced tools, and a production-signed upgrade. The Capacitor release stays on `main` until these gates are met.

The [application check for ceed223](https://github.com/basittv17-creat/Voting-Poster-Maker/actions/runs/44998128942) passed both GitHub jobs, including four API 35 instrumentation tests. Full legacy parity, the remaining editor features and the required production-signed in-place upgrade are still open.

## Mask, Photo Picker and legacy preset follow-up

The offline background preview now has Erase and Restore brushes with adjustable size and edge feathering. The original stays intact. The legacy audit found eleven canvas choices including the original 1280 × 1100. Native now offers all eleven and a Canvas size export option. The eight text presets carry their legacy fill, outline and glow settings using Android font equivalents. These changes do not establish visual parity across the whole editor.

CI covers layered 3840 × 2880 PNG output, mask pixels, the compare/refine/apply/undo flow, and system Photo Picker import and replacement for each A/B and Single slot. See the current PR checks for the outcome of these scenarios. Full device/layout and share-recipient coverage, remaining editor tools, legacy visual parity and production-signed in-place upgrade are still release gates.


## 26 Nov 2026 preparatory cutover correction (NOT released)
`main` changed after the native PR began: it now ships the owner's desired `voting_poster_icon.webp` launcher asset and has versionCode 11. The native branch now reuses the exact **current main icon blob** as native `@drawable/voting_poster_icon`/`roundIcon` and increments native versionCode to **12**. These are preparatory source corrections, not proof of signed upgrade or old-app parity. Both outstanding migration checks remain blocking: compare all legacy functions, test real signed in-place upgrade with the authorized certificate and test all intended supported Android versions. Preserve existing production `main` and do not delete `www/index.html` until its build-time frame extraction dependency is replaced. **Never modify Voting-Pro**.


## 26 Nov 2026 legacy-source decoupling (PR only)
The native Gradle build no longer depends on the 4.3 MB HTML source to extract voting-frame PNGs. Two used legacy frames and the unused third frame are preserved as native `assets/frames/*.png`. This permits a future native-only `main` release without shipping a WebView or relying on legacy JavaScript. The **existing installed Capacitor app and current main release remain unchanged** pending signed upgrade, verified app parity, real-device QA, and native release workflow cutover. Icon `voting_poster_icon.webp` remains identical to the current owner's icon on main; native versionCode is 12 vs main 11.


## Latest native typography candidate — December 3, 2026

The current branch candidate is **10.8 / versionCode 18**. Text editing now adds independently adjustable text-box width/height, strikethrough, Unicode-safe character limits, and a typography reset that preserves text and geometry. Existing RTL/LTR, vertical alignment, case transforms, Android font families, imported fonts, auto-fit, custom colors, gradient fills, rounded text plates and shadow offsets remain covered. My Designs now supports confirmed deletion with shared-asset protection and serialized save/delete operations. Only the Kotlin native module is used for the native app build; legacy Capacitor Java/JavaScript files remain separate as migration reference.


## Native level-up candidate — December 3, 2026

The next native candidate is **10.9 / versionCode 19**. The gallery now offers 10 Voting and 8 Single Poster templates. Saved projects can be duplicated as independent editable documents with remapped layer IDs and safely shared imported media. The layer inspector includes rotation-aware smart alignment to canvas edges and center. Canvas pan is constrained to the actual zoom overflow; photo selection has an explicit contextual label; autosave coalesces queued snapshots before delete barriers. Renderer font caching is bounded, image sample-size calculation is overflow-safe, text auto-fit searches for a fitting size, and exports over 20 megapixels are rejected before bitmap allocation.

The latest CI checkpoint on version 10.8 compiled, passed unit tests and lint, and produced a signed candidate; its API 35 offline-device suite exposed a photo-selection interaction regression and an overly strict RTL glyph-bound assertion. These are being corrected and the device suite must pass again before this 10.9 candidate is treated as verified. The existing Capacitor main release remains untouched.
