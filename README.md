<div align="center">

# KMReader for Android

**Native Jetpack Compose Komga client for Android.**

[![Android](https://img.shields.io/badge/Android-9.0%2B-green.svg)](https://www.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-purple.svg)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/Jetpack-Compose-blue.svg)](https://developer.android.com/compose)
[![Komga](https://img.shields.io/badge/Komga-1.20%2B-orange.svg)](https://komga.org/)

</div>

KMReader for Android is the Android client of the KMReader family, built and maintained
inside the [kmworks](https://github.com/kmworks) organization next to
[kmreader](https://github.com/kmworks/kmreader) (iOS, macOS, tvOS) and
[kmrs](https://github.com/kmworks/kmrs) (Komga-compatible server).
It is an official sibling app — not a fork, re-skin, or third-party port — and it follows the
same design contract as the Apple app: identical information architecture, feature set, and
navigation model, translated to Android containers only.

## Features

### Readers

- **DIVINA reader** for CBZ/CBR image pages: LTR, RTL, and vertical/webtoon directions; spreads with
  wide-page splitting and solo cover pages; double-tap and pinch zoom with pan; configurable tap zones
  and long-press action; page transitions, page shadow, progress bar, and chrome gradient; border
  cropping; preload profiles; per-book preferences; keep-screen-awake.
- **Waifu2x page upscaling** on Vulkan-capable devices: 2x page enhancement through ncnn, with an
  automatic trigger based on how much the screen enlarges a page, denoise levels, FP16/FP32
  precision, configurable preload-ahead, and an enhancement cache; available from reader defaults
  and the reader settings sheet.
- **AI manga translation** with on-device RT-DETR or Koharu Layout HighRes detection and selectable
  OCR: manga-ocr for Japanese, Kemolate for Japanese/Korean/Chinese/English, or high-accuracy Hayai
  v2.7 for Japanese/Chinese/Korean/English. Detection and recognition models
  have separate libraries with verified **Download & Use**, downloaded-model selection and safe deletion;
  translations into 42 target languages send only recognized text to your BYOK large model (OpenAI
  Chat/Responses or Gemini), never page images. Reasoning controls follow models.dev capabilities and
  actual provider responses. Translations render back into the original bubbles with sampled colors,
  feathered covers and horizontal/vertical typesetting, with per-page/per-book controls, automatic
  translation of single or dual spreads, prefetch, and a Room cache keyed by the selected models and
  resolved languages.
- **EPUB reader** on the WebView + ReadiumCSS path: theme presets, typography (font size, weight,
  line height, margins, columns), publisher styles, flow style, page-turn animation, nested table of
  contents, importable custom fonts, and bookmarks that sync with kmrs v0.27.6+ while Komga and
  Local Mode keep them on device.
- **PDF reading** through the DIVINA reader: a PDF book is treated as one page per sheet, so
  paging, zoom, reading direction and the end-page flow all work exactly as they do for an archive,
  both online and from a downloaded `book.pdf` rasterized on demand.

### Browse and discovery

- **Dashboard** with Keep Reading, On Deck, Recently Added, Recently Updated, and Read Lists in
  Progress sections; per-section card style, ordering, visibility, and dedicated section pages.
- **Library browse**: content-type chips with counts, library scopes, sort and layout switching
  (list / grid / large grid), and filters for reading status, one-shots, authors, tags, notable
  entities, publishers, genres, age ratings, languages, release years, and series status — with
  all/any matching and saved filter presets.
- **Lists**: collections, ordered read lists, and smart lists, including the condition builder
  (field / operator / value, match all or any, book or series target) and list creation from anywhere.
- **Search** tab with series, books, read lists, and collections results.
- **Series, book, and one-shot detail** pages: hero with server-side thumbnail, action card,
  metadata, tracker section, `More` menu (edit, komf identify), and multi-select batch actions
  (mark read/unread, download, add to list, delete).

### On My Device (Local Mode)

A complete offline instance, no Komga server required. Enter it from the sign-in screen or the
On My Device card on the server account page; the saved server session is kept, so switching back
never needs a new login. Local Mode uses the same tabs, detail pages and readers as a server — it is
an instance, not a second app.

- **Managed imports** (CBZ/CBR/ZIP/PDF/EPUB; `.rar` is treated as CBR) from the library tab or from
  Open-In / share sheets. Files stream into staging, are hashed while copying, and commit through a
  WorkManager queue whose rows outlive the process, so an interrupted import resumes. Duplicates are
  detected by content hash, a pre-flight check refuses an import that does not fit in free storage,
  and a full disk is reported instead of retried.
- **Linked folders** through SAF: pick a directory and it becomes a library of its own. First-level
  sub-directories are series, files at the root are one-shots (a folder can be marked one-shot to
  drop the grouping), and EPUB metadata can name a series. Scanning happens on add, on demand, and on
  returning to the foreground (throttled to one pass per 30 seconds) — there is no periodic
  background scan. A linked original is never modified or deleted, a moved or renamed file keeps its
  book id and reading progress by content hash, and a revoked grant fails the scan without pruning
  a single row.
- **Reading** uses the same DIVINA/PDF/EPUB readers with local reading progress, EPUB positions and
  bookmarks, and reading statistics computed from the device catalog.
- **Lists** come from two places and both are editable: what the files declare in ComicInfo
  (`SeriesGroup` → collections of series, `AlternateSeries`/`StoryArc` + their numbers → read lists
  of books, mapped the way Komga's `ComicInfoProvider` maps them) and what you create on the device.
  Create, rename, delete, add and remove members, and reorder by dragging in member-management mode
  (list layout, with the list's Ordered flag on). A rescan merges the file's declaration with your
  edits instead of reverting them, and library scope, pins and filter presets are remembered per
  instance. Book, series and one-shot metadata can also be edited on device: the override lives in
  the local catalog and outranks the file on rescan, while the original file is never modified.
- **Not available locally**, because they need a server: downloads and share links, komf/tracker
  integrations, smart lists and SSE-driven updates. Their entries are hidden rather than shown as
  controls that can only fail.
- **Storage**: durable rows live in `kmreader_local.db` (explicit migrations, never a destructive
  fallback), managed originals under `filesDir/local-library`, and everything derived — pages,
  covers, materialized copies — under `noBackupFilesDir` or the cache, so a cache wipe costs a
  re-render and never a book. Only an explicit delete removes a managed original.

### Downloads

Downloads are managed on device with WorkManager: a download list and queue with pause, resume,
retry, and cancel, library-scoped auto-download of unread books, a Wi-Fi-only constraint, storage
usage, and cleanup of downloaded books. Downloads are chosen per book format, and the readers read
them from disk so a downloaded book opens without the server:

| Book format | Stored as | Read offline by |
| --- | --- | --- |
| CBZ (zip comic archive) | one `book.cbz` file | DIVINA reader, pages extracted on demand |
| CBR and Divina-compatible EPUB | page images | DIVINA reader, page files |
| EPUB (webpub) | one `book.epub` file | EPUB reader, resources read straight from the zip |
| PDF | one `book.pdf` file | DIVINA reader, pages rasterized from disk on demand |

Divina rendering places local page files in front of the network, EPUB resources fall back to the
server when a zip entry is missing, and read progress and table-of-contents links are compared after
normalizing href spelling. Offline browsing mode (browsing the server library while disconnected) is
intentionally out of scope (see [Platform differences](#platform-differences)).

### Server and sync

- Multiple Komga servers with instant switching; sign in with username/password or an API key.
  Library scope, pinned libraries, pinned collections and read lists, and saved filter presets are
  kept per server, so a switch never shows another server's selection and every server starts with
  all libraries in scope.
- Komga API **v1 and v2** through a Retrofit client generated from the pinned
  [`api/openapi.json`](api/openapi.json) snapshot, so the wire contract is versioned with the app.
- Server-sent events for real-time library updates, client settings sync, reading stats, and an
  in-app log viewer with share/export.
- Network settings (timeout, concurrency), image cache usage and cleanup, true-black theme, and app
  icon variants (primary / classic / legacy).
- **Update check** on the About page: the app looks up the latest [GitHub
  release](https://github.com/kmworks/kmreader-android/releases) at launch, at most once a day, and
  prompts when the tag is newer than the installed build. The switch turns the automatic check off,
  `Check Now` queries on demand, and `Download` opens the release APK matching the device's ABI in
  the browser, falling back to the universal APK (no installer integration, no storage permission).

### Tracking and metadata

- Tracker accounts for **AniList, MyAnimeList, Bangumi, and MangaBaka**, with series binding, link
  editing, progress mapping, and remote progress (requires a kmrs server).
- **komf** integration for Identify and metadata matching on servers that provide it.

### Platforms

Phones and tablets in one build: bottom navigation on phones, a floating capsule navigation bar on
tablets (≥840dp), and the wide detail layout from the Apple app at ≥960dp with a golden-ratio info
rail of `max(38.2%, 340dp)`. UI is monochrome Material 3 — no brand color, no gradients, no
invented variants. On a Komga server, list and collection covers are the server-generated thumbnails.

The UI ships in English, Simplified Chinese, Traditional Chinese, and Japanese.

## Screen map

The Compose sources under `app/src/main/java/com/kmworks/kmreader/ui/` are the source of truth for
the shipped layout and states; the table maps each feature area to its screens.

| Area | Screen |
| --- | --- |
| `ui/dashboard` | Dashboard, section detail, dashboard customization |
| `ui/library`, `ui/browse` | Library browse, filters, search |
| `ui/lists` | Collections, read lists, smart lists, detail and edit sheets |
| `ui/detail` | Series, book, one-shot detail; edit and komf sheets |
| `ui/reader` | DIVINA and EPUB readers, waifu2x upscaling, settings, custom fonts |
| `ui/offline` | Download management |
| `ui/tracker`, `ui/stats` | Tracker accounts and reading stats |
| `ui/settings` | All settings sub-pages, servers, logs, about, licenses |

## Platform differences

Deliberately not implemented, mirroring the scoping of the Apple app to Android:

- Panel-split reading mode (CoreML shot detection) — not implemented.
- Manga translation overlays — not implemented; waifu2x page upscaling is implemented in the
  DIVINA reader.
- EPUB CoreText layout engine — EPUB always uses the WebView + ReadiumCSS path.
- Page-curl transition — only scroll/cover/refresh transitions are offered (Refresh is the
  Kindle-style soft-edged sweep; page-curl remains unimplemented).
- iOS accessory bar and iOS-only integrations (widgets, Live Activities, Spotlight, Live Text).
- Offline browsing mode — downloads and download management are kept.

Tracker, komf, and reading-stats screens are capability-gated the same way as in the Apple app
(server support detected at runtime), so they are absent rather than broken on plain Komga.

## Requirements

- **JDK 17**
- **Android SDK 37** (`compileSdk = 37`, `minSdk = 28`, `targetSdk = 36`)
- **Gradle 9.7.1** — pinned by the committed wrapper, so `./gradlew` downloads it; no separate
  Gradle installation is needed (Android Studio works too).

`local.properties` must point at your SDK:

```properties
sdk.dir=/path/to/Android/Sdk
```

## Build and run

```bash
./gradlew :app:assembleDebug        # APK at app/build/outputs/apk/debug/
./gradlew :app:installDebug         # install on a connected device
./gradlew :app:lintDebug            # lint gate; app/lint-baseline.xml freezes pre-existing findings
./gradlew :core:api:openApiGenerate # regenerate the API client from api/openapi.json
```

On Windows run `gradlew.bat` instead, for example `gradlew.bat :app:assembleDebug`.

Or open the repository root in Android Studio and run the `app` configuration.

The OpenAPI client is generated at build time into `core/api/build/generated/`, with a small set of
deterministic post-generation fixes for known kotlin-generator quirks (see
[`core/api/build.gradle.kts`](core/api/build.gradle.kts)). Never hand-edit generated sources; update
[`api/openapi.json`](api/openapi.json) and its [`sha256`](api/openapi.json.sha256) deliberately.

## Releases

The version lives in [`app/build.gradle.kts`](app/build.gradle.kts). Bumping `versionName` (and
`versionCode`) on `main` makes the [`Release`](.github/workflows/release.yml) workflow build the
ABI-specific and universal APKs, add matching `sha256` files, and publish `v<versionName>`; a run for
an already published version does nothing.

Release builds are minified with R8 (`isMinifyEnabled` and `isShrinkResources`) and signed with the
configured keystore. Once the repository secrets `KEYSTORE_BASE64` (base64 of the keystore),
`KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` are set, the workflow publishes
`kmreader-arm64-v8a-<version>.apk`, `kmreader-armeabi-v7a-<version>.apk`, and the universal
`kmreader-android-<version>.apk`. The ABI-specific names deliberately differ from the legacy prefix
so older in-app updaters continue to select the universal APK instead of an arbitrary architecture.
Without signing secrets the workflow falls back to debug-signed APKs with `-debug` before `.apk`, so
the channel keeps working before the keystore exists — such builds are installable but cannot upgrade
a properly signed build in place.

For a local release build, put the same values in an untracked `keystore.properties` at the
repository root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) and run
`./gradlew :app:assembleRelease`.

## Project layout

```
api/          Pinned OpenAPI snapshot + hash (the API contract)
core/api/     Retrofit client generated from api/openapi.json
app/
  core/       Data, network, downloads, readers (EPUB/PDF/DIVINA), tracker, komf,
              settings, SSE, stats, logging
  data/       UI navigation and page models
  ui/         Compose screens, per feature area; ui/components for shared UI
  cpp/        ncnn/waifu2x JNI bridge for page upscaling
```

## Compatibility

- Komga 1.20.0+ (API v1 and v2).
- Responses from an older server decode tolerantly: a field the pinned OpenAPI
  snapshot declares required but the server does not send (for example
  `notableEntities`, added in Komga 1.29) reads as an empty value instead of
  failing the whole page, matching the optional properties of the Apple app.
- Enhanced features (trackers, smart-list editing, reading stats, client settings sync, EPUB
  bookmark sync) require a [kmrs](https://github.com/kmworks/kmrs) server or a server with the
  corresponding integration; EPUB bookmark sync needs kmrs v0.27.6+.

## Community

- [Discord](https://discord.gg/WQtE6VhjpP)

## Acknowledgements

KMReader for Android is built on Jetpack Compose and Material 3, Coil, OkHttp, Retrofit,
kotlinx.serialization/coroutines, Room, DataStore, WorkManager, Hilt, libarchive (RAR/CBR
decoding) and ncnn (waifu2x page upscaling). Manga translation runs ONNX Runtime and TensorFlow Lite
on device, using the ogkalu/comic-text-and-bubble-detector, mayocream/koharu-layout-highres,
kha-white/manga-ocr, azeranex/kemolate-ocr and Hayai OCR v2.7 models. BYOK reasoning capabilities use the public models.dev metadata directory; provider credentials
are never sent to it. EPUB rendering follows the Readium CSS approach;
PDFs are read page-by-page through the DIVINA comic reader, with downloaded PDFs rasterized on
demand using the platform `PdfRenderer`.
The in-app licenses screen shows the license of each bundled component.
