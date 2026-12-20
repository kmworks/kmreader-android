# AGENTS.md

Guidance for AI agents working in this repository.

## What this is

KMReader for Android — a native Jetpack Compose client for [Komga](https://komga.org/) servers
(API v1/v2), part of the kmworks family. It is the Android sibling of the Apple app
([kmreader](https://github.com/kmworks/kmreader)), and **iOS parity is the design contract**:
same information architecture, feature set, and navigation model, translated to Android
containers only. When behavior is ambiguous, mirror what the iOS app does — most non-trivial
code comments reference the iOS counterpart by name (`PaginationState.replaceItems`,
`coverCacheExpirationDays`, …); keep those references accurate when you change behavior.

## Build and test

- **JDK 17**, Android SDK (`compileSdk = 37`, `minSdk = 28`, `targetSdk = 36`).
  `local.properties` must point at the SDK. Gradle is pinned by the wrapper — always use
  `./gradlew` (`gradlew.bat` on Windows), never a system Gradle.

```bash
./gradlew :app:assembleDebug        # APK at app/build/outputs/apk/debug/
./gradlew :app:compileDebugKotlin   # fast compile check after an edit
./gradlew :app:testDebugUnitTest    # JVM unit tests (JUnit 4 + kotlinx-coroutines-test)
./gradlew :app:lintDebug            # the lint gate (see below)
./gradlew :core:api:openApiGenerate # regenerate the API client (see below)
```

- Tests live in `app/src/test` only; there is no `androidTest`. They are plain JVM tests —
  no Robolectric, no Compose UI tests. Follow the existing style when adding one.
- **Lint gate**: Android Lint fails the build on errors (`abortOnError`), and CI runs
  `:app:lintDebug` on every push and PR. `app/lint-baseline.xml` freezes the findings that
  predate the gate, so only NEW issues fail. Fix the issue, or — deliberately, never casually —
  regenerate the baseline by running `:app:lintDebug` with the baseline file removed.
- CI (`.github/workflows/ci.yml`) additionally runs the unit tests, the API decoding tests, and
  both debug and unsigned-release (R8) builds.

## Project layout

```
api/          Pinned OpenAPI snapshot + sha256 — the versioned wire contract
core/api/     Retrofit client GENERATED from api/openapi.json (openApiGenerate runs at build time,
              plus deterministic post-generation patches in core/api/build.gradle.kts)
app/src/main/java/com/kmworks/kmreader/
  core/       Data, network, downloads, readers (EPUB/DIVINA), tracker, komf,
              settings, SSE, stats, logging, local (durable local library foundation)
  data/       UI navigation and page models
  ui/         Compose screens per feature area; ui/components holds shared UI
```

**Never hand-edit generated sources** under `core/api/build/generated/`. Change
`api/openapi.json` (and its `.sha256`) deliberately, or adjust the deterministic
post-generation fixes in `core/api/build.gradle.kts`.

## Architecture essentials

- **DI**: Hilt everywhere. ViewModels are `@HiltViewModel`; singletons take an application
  `CoroutineScope` for fire-and-forget work. Composables that need a singleton reach it through
  `EntryPointAccessors` (see `ImageLoaderEntryPoint` usage in `ui/components/Components.kt`).
- **Session identity**: `ActiveSession` (`Komga` / `Local` / `SignedOut`) is the source of truth,
  not a non-null `ServerConfig` or `clients != null`. Local Mode has the fixed `LocalInstance.ID`
  and never builds `ApiClients`, so it cannot reach the saved Komga server. The Komga credentials
  stay in DataStore while Local is active: returning to the server must not need a new login.
- **Per-instance preferences key on the session, not on the saved Komga config**: `AppSettingsStore` and
  `FilterPresetStore` read `serverConfig.activeSession` through `ActiveSession.instanceStorageKey()`.
  A Komga session keeps its historical key, On My Device gets `local#…`. Reading `serverConfig.config`
  instead stored a local library scope in the preserved server's namespace, so switching instances
  showed the other one's library ids and overwrote its remembered choice.
- **Two session flows, and which one a content load may use**: `activeSession` flips the moment
  DataStore publishes a configuration; `SessionManager.clients` is rebuilt from that same write a
  moment later, and a Local → server switch starts from *no* client at all. Every repository reads
  `clients.value` when called and answers with **nothing** (empty list, null body) while that client
  is missing, so a collector that reacts to `activeSession` and queries immediately can publish a
  blank screen — or the previous instance's content — and never be corrected, because nothing
  re-emits once the client exists. A screen that *loads data* must therefore collect
  `SessionManager.contentSession`, which publishes a server only once its client is built (Local at
  once, signed out as itself); `activeSession` stays the flow for what the UI draws (tab skeleton,
  `isLocal` flags, server-only rows). A query key must also carry the instance: identical scope and
  filters on two instances (both unfiltered, same search text) is not the same result set, so the
  library `Query` and the browse reuse keys include `cacheNamespace`.
- **A downloaded book carries its own presentation state**: `filesDir/downloads/<id>` keeps `cover.img`
  and `book.json` (a serialized `BookDto`) beside the content, and `OfflineProgressStore` keeps its
  progress mirror/queue. The detail page paints that snapshot first and lets the live answer overwrite it
  (`BookDetailViewModel`, `DownloadedBookSnapshot`), so opening a download offline shows cover, metadata
  and the read button's page instead of the shell it was navigated from. Never read progress from the
  network alone either: `bookDetail` answers null offline, and `OfflineProgressResolver`
  (pending > server > mirror) is where a resume point comes from.
- **Local Mode foundation**: `kmreader_local.db` is a durable user catalog, physically separate
  from the disposable `kmreader_cache.db`; it has no destructive fallback and exports schema.
  Managed originals live under `filesDir/local-library`, derived content under `noBackupFilesDir`,
  and all catalog/file mutations go through `LocalLibraryReconciler`. A local source file is never
  cache-owned: only an explicit delete may remove a managed original, and a linked SAF original is
  never modified or deleted.
- **Local Mode is an instance, not a second app**: it uses the same tab skeleton and screens as a
  server. Every repository that feeds a list (`LibraryRepository`, `SeriesRepository`,
  `BookRepository`, `SearchRepository`) answers Local by dispatching to `LocalCatalogRepository`,
  which projects rows into the Komga DTOs the screens already speak (`local-book-` /
  `local-series-` prefixes, `LocalIds`). Discovery/ordering lives in `LocalBrowse` and runs over the
  whole catalog before a page is cut, so filtering and sorting stay correct across pages. Never
  branch on `clients == null` to detect Local Mode — test the session or the id; a screen that keys
  its "has session" flag on `clients` reads Local as signed out.
- **Local Mode content**: `ReaderRepository`, `DetailRepository` and `ActionRepository` dispatch
  local ids too, so the detail pages and the reader are shared, not mirrored. Covers are *registered*
  only when already derived (`LocalPageProvider.existingCoverFile`): rendering page 1 inside list
  projection stalls a large shelf, so the one render happens on the import path instead.
  Managed imports (CBZ/CBR/ZIP/PDF/EPUB; `.rar` is CBR) stream into staging, hash while copying, and
  commit through the reconciler under a WorkManager job whose row outlives the process; a committed
  import notifies `ContentChangeBus` so open shelves re-read, and pages/covers are derived into the
  rebuildable `local-derived` / cache directories on demand. The import button and its queue state
  live on the library tab (`LibraryUiState.isLocal`).
- **Local archives**: `LocalArchive` is the one page/ComicInfo reader for CBZ/ZIP and CBR/RAR.
  `ZipLocalArchive` keeps `ZipFile`; `LocalRarArchive` uses libarchive (RAR4/RAR5) — the same engine
  iOS uses — and opens a fresh cursor per operation, so every entry is consumed or skipped before
  advancing. Import, linked-folder scan, metadata and page extraction all dispatch through this
  interface; never add a second ZIP/RAR branch to those callers. Encrypted RAR fails closed.
- **One binary source for local bytes**: `LocalBinarySource` (`ManagedLocalSource` /
  `LinkedLocalSource`) is the only way pages, PDFs and EPUBs reach a local file. A linked SAF
  document that cannot be seeked is materialized into `local-derived/<bookId>/materialized` — derived,
  rebuildable, never the original. `PdfDocumentHolder` opens a `ParcelFileDescriptor` so a linked PDF
  is read in place when the provider allows it.
- **Linked folders are libraries**: a SAF tree picked with `ACTION_OPEN_DOCUMENT_TREE` becomes
  `local-linked-<hash>` in `local_sources`, so `LocalCatalogRepository.libraries()` returns the managed
  shelf plus every folder and the scope pickers keep working (`LocalBrowse`/`LocalCatalogRepository`
  filter by `libraryIds`). The scan walks the root and one level down — a first-level sub-directory is
  a series, files at the root are one-shots unless their EPUB metadata names a series; a folder the
  user marks one-shot (`LocalSourceEntity.oneshotLibrary`) drops the grouping instead, so its
  sub-directories still contribute their files as individual books. It
  **never prunes on failure**: a revoked grant or one unreadable directory marks the source `FAILED`
  and leaves every row alone. A moved/renamed file is adopted by `fullHash`, keeping its `bookId` and
  progress. Removing a folder deletes rows only; the files are never touched.
  Scan *timing* is iOS parity, not a background service: nothing schedules a periodic scan, and a
  linked folder is only walked on add, on an explicit rescan, or by the automatic pass on returning
  to the foreground — `LocalLinkedLibraryManager.scanOnForeground`, throttled to one pass per
  `FOREGROUND_SCAN_INTERVAL_MS` (30 s, iOS `reconcileOnForeground`'s `automaticScanInterval`). A
  failed automatic pass clears the throttle so the next return retries.
- **Local EPUB**: `LocalEpub` parses the OPF for metadata (Calibre `calibre:series`, EPUB 3
  `belongs-to-collection` + `collection-type=series`, cover), refuses DRM fail-closed, and decides
  whether the file is really a comic (≤15 characters of body text and exactly one manifest-declared
  raster image per spine page, an image spine item counting as a page). That is Komga's
  `EpubExtractor.getDivinaPages` rule at its default `epub-divina-letter-count-threshold`, the same
  one iOS' `LocalEpubDivinaAnalyzer` implements — keep the two in step.
  A comic EPUB is DIVINA content (`epubDivinaCompatible`) and opens in the comic reader; a text EPUB
  opens in the EPUB reader, whose data channel is `LocalEpubContent` behind the same `EpubRepository`
  calls a server book uses (`manifest` / `positions` / `savedProgression` / `reportProgression`).
  Positions are local (`local_epub_positions`), bookmarks use the session namespace, and a missing
  resource must never fall back to the server.
- **Local books all belong to a series**: a one-shot is a one-book series keyed by its `bookId`, for
  linked and managed rows alike, so the library tab's default series browse shows it. A real series is
  keyed by its title (managed) or its folder / EPUB metadata (linked); `rebuildSeries` recomputes the
  aggregates and drops a series whose last volume left.
- **Open-In is an import, not an upload**: `ExternalImportActivity` (exported, translucent) receives
  `VIEW` / `SEND` / `SEND_MULTIPLE` for the formats the readers open and queues the files through
  `LocalImportManager.enqueueAll` (deduplicated against jobs still copying). While a Komga session is
  active it asks first — KMReader has no write API, so the file becomes a local book and the server is
  not touched. Never auto-switch instance after an import.
- **Local collections and read lists are declared *and* editable**: `LocalLists.derive` maps ComicInfo
  the way Komga's `ComicInfoProvider` does — `<SeriesGroup>` puts the *series* in a collection,
  `<AlternateSeries>` + `<AlternateNumber>` and `<StoryArc>` + `<StoryArcNumber>` put the *book* in a
  read list ordered by those numbers (paired by index, one number covering every arc, none meaning
  declaration order). On top of that the user can create, rename, delete and re-member any list, and a
  scan must not undo it: every list row carries an owner (`LocalListOrigin.DERIVED` / `USER`, plus
  `deleted` on a list and `removed` on a member), and `LocalListMerge` folds the stored intent into the
  derivation — a user-added member wins and keeps its place, a removed derived member leaves a
  tombstone, a renamed list keeps its name (`origin = USER`), a deleted declared list stays a
  tombstone, and a list whose declaration vanished survives only if the user put something in it.
  `LocalLibraryReconciler.rebuildLists` writes that merge wholesale after a scan, import or delete, so
  a removed volume cannot linger in a list; ids come from the list's name
  (`LocalIds.collectionIdFor` / `readListIdFor`), so a rebuild keeps them — and so "create a list with
  an existing name" means *that* list, never a twin. All writes go through the reconciler (same gate),
  and `ListRepository` / `ActionRepository` dispatch local ids and broadcast the same
  `ContentChange`s as the server path. Emptying a list by removing its members is refused, like Komga.
  On the UI side the two list detail pages gate member management on `canManageMembers`
  (`isAdmin || local`) — not on `isAdmin`, which still hides the server-only batch actions (edit
  metadata, delete files, komf). A scope still filters lists by whether a member belongs to the
  selected libraries.
- **List order is a real Komga sort property, not an absent sort**: the kmrs webui sends
  `sort=collection.number,asc` / `sort=readList.number,asc`, so Android uses those same tokens
  (`listOrderTokenFor`) instead of suppressing the sort parameter. List detail pages default to it
  (`defaultListOrderOptions`), it leads the options sheet's vocabulary (`listOrderSortFields`), it has a
  direction like any field, and the chip reads 列表顺序. Locally the same token means `sortNumber` order
  (reversed when descending); any other field goes through `LocalBrowse`. `normalizeSortField` keeps the
  token only for panels that offer it (`allowListOrder`), mirroring relevance on the search tab. A drag
  commits the membership order (`reorderCollectionSeries` / `reorderReadListBooks`), which is exactly
  what this sort returns, so a reload cannot undo it.
- **Local member queries must read the conditions**: a collection/read list detail pins its membership
  through `extraConditions` (`collectionId` / `readListId`) in `browseSeriesPage` / `browseBooksPage`,
  so the local branch of those two methods has to answer `collectionSeries` / `readListBooks` — a
  plain `seriesPage` / `booksPage` there answers with the *whole shelf*. Drag ordering lives in
  member-management mode, list layout only (`MemberReorderState`): the gesture owns the visible order
  until release, then one write commits the full membership (`ActionRepository.reorderCollectionSeries`
  / `reorderReadListBooks`). Locally that renumbers `sortNumber`, marks the moved members `USER` and
  the collection `ordered`, which is exactly why a later derivation keeps the manual sequence.
- **Local metadata is editable, and the edit outranks the file**: `local_books.metadataEdited` /
  `local_series.metadataEdited` (schema v5) mark a row whose metadata the user changed on device.
  `LocalLibraryReconciler.updateBookMetadata` rewrites `metadataJson` plus the searchable index, and
  `updateSeriesMetadata` merges a patch into the previous override (`LocalSeriesMetadata.plus`), so an
  untouched field is never cleared. A linked-folder rescan preserves those rows' metadata/title/number
  (`LocalLinkedLibraryManager`), and a series rebuild carries the flag. The file itself is never
  modified — the catalog row is the metadata, exactly like a linked original.
- **Local Mode hardening**: `LocalStorageBudget` pre-flights a managed import (source size + headroom)
  and treats `ENOSPC` as final rather than retryable; `CoverMissCache` remembers "this book has no
  cover" for ten minutes so a shelf does not re-decode the same failure on every pass;
  `LocalMetadataCache` memoizes decoded metadata per `(bookId, metadataParserVersion, lastModifiedAtMs)`
  because list projections otherwise parse every row's JSON on every query. Do not put a decode back on
  the hot path without one of these.
- **Local reading stats are their own source**: `LocalCatalogReadingStats` reads `kmreader_local.db`
  only (zero network), keeps the library filter, and reports minutes read from
  `local_reading_progress.readingTimeSeconds` — which a server cannot. `LocalReadingStats` stays the
  Komga-offline cache fallback; the two must not be merged, or one instance reads the other's books.
  `ReadingStatsViewModel` picks between them from `activeSession`.
- **Entering and leaving Local Mode**: the ways in are the sign-in screen (`Use On My Device`) and the
  On My Device card at the top of 服务器账户 — the page that answers "which instance am I in", and the
  same page that lists the servers back. Settings has no local row: its account group lists accounts,
  and a local library is not one. The way out is that saved-server list: its cards must stay tappable,
  because the preserved Komga credentials are *not* an active session. Never derive "which instance is
  active" from a non-null `ServerConfig` there — On My Device keeps the config on purpose, and marking
  that row Active also disables its tap, which locks the user inside Local Mode.
- **Server-only controls inside shared screens**: Local Mode reaches the same detail pages and
  settings as a server, so every feature that needs one must hide its *entry*, not just fail. Three
  shapes recur and each has bitten this codebase: a hard-coded sample list rendered when
  `clients == null` (tracker accounts, custom fonts) puts fake data on screen as the user's own; a
  download/share action whose state or URL cannot exist locally (a local book *is* the file, a page
  link needs `/book/{id}/page/{n}`) becomes a dead control; and a capability page with nothing
  behind it (SSE, collections/read-list scopes) opens onto a permanent empty state. iOS hides these
  rows; so does `SettingsScreen`/`BrowseScreen`/both detail screens now. `ServerReachability.offline`
  is likewise reset by `SessionManager` when no Komga config owns the app, so a saved server's last
  outage cannot mark the local shelf offline.
- **Images**: Coil 3, split into two authenticated loaders owned by `ImageCacheStore` — page
  images vs covers/thumbnails, each with its own disk cache namespaced per server instance.
  Cover URLs carry a `cv` stamp (`CoverCacheStamps`) that *is* the cache-busting key: the stamp
  table publishes `null` until its DataStore snapshot is loaded, and composables must not stamp
  or fetch before that (see the commit `fix(covers): settle the stamp table…`). Cover identity in
  the UI is an Int stable id; `CoverUrlRegistry` maps stableId → Komga DTO id and builds the URL.
- **Manga translation** (`core/mangatranslation`, PRs #182/#187): on-device bubble detection and OCR with a
  BYOK cloud translator, mirroring iOS `MangaTranslation`. **Page images never leave the device** —
  detection (`inference/OnnxTextDetector`, RT-DETR over ONNX Runtime) and recognition through the
  selectable `DetectorFactory` / `RecognizerFactory` (RT-DETR or Koharu r768; manga-ocr over LiteRT,
  Kemolate or Hayai v2.7 over ONNX) run offline;
  only the recognized text is
  sent to the user's own large model (`network/TranslationProvider`, OpenAI Chat / Responses / Gemini).
  Reasoning controls are metadata-driven, never model-name special cases: `ModelsDevDirectory` reads
  `reasoning`/`reasoning_options` from models.dev (24-hour public cache, no credentials), persists them
  on `TranslationProvider`, and `ThinkingCapabilityRegistry` learns any effort the real endpoint rejects
  so the request drops it and retries while the provider dialog updates. Do not hardcode per-model
  effort lists when the directory or an actual server response can supply them.
  Models download from HuggingFace or versioned GitHub model Releases with a pinned immutable
  revision/artifact + byte/sha256 verification and
  `.tmp` re-download on failure (`inference/ModelManager`, catalog in `BuiltInModels`). Model selection
  follows the iOS role-based library: detector/recognizer panels are independent, only downloaded
  packages are selectable, Download & Use selects automatically, and deletion confirms and clears the
  selection. `MangaModelLibrary` resolves only a ready package of the requested role (explicit pick,
  then legacy fallback); detection, `RecognizerFactory` and the reader cache signature must all use
  that same resolution so switching models cannot run the old engine or replay its translations.
  Two contracts are easy to
  get wrong and are covered by JVM tests: the detector emits boxes in **original-image pixels** (never
  re-scale by the 640 canvas) as nested `[1,300]` tensors that need unwrapping, and the OCR decoder
  takes integer `input_ids` autoregressively (embeddings live inside the model, not in a separate file).
  Koharu has its own r768 top-left white letterbox, ImageNet normalization and query/class top-k
  postprocess — never reuse RT-DETR's 640 stretching, pixel boxes or free-text thresholds. Hayai uses
  the ONNX `spatial_shapes` / `l_vis_arange` / `past_attention_mask` contract (not Apple CoreML's
  `unshuffle` / causal-flow / mRoPE tensors); NaFlex, position interpolation and ByteLevel decoding are
  pure JVM-tested code, K/V tensors pass directly between Ort results, and one bad crop is skipped
  without failing the page. Keep only one active recognizer session and close it on model switches.
  `tools/models/export_koharu_r768.py` reproduces the detection-only r768 artifact from pinned weights;
  do not substitute the 1920px community ONNX and merely change its input size.
  `MangaTranslationService` orchestrates cache → detect → OCR → translate → store; `TranslationStore`
  (Room) keys entries on instance/book/page/split/rotation/model + provider signatures, and
  `modelSignature` embeds a code-version token (`android-N`) that is bumped on every recognition-code
  fix so stale wrong results cannot be replayed. Language handling (`model/MangaTranslationLanguage`)
  prefers the series' language metadata, skips translation when source == target including variants,
  and localizes the 42-language picker (generic zh plus explicit zh-CN / zh-TW variants). In the reader, translation is session-scoped per book
  (`ReaderViewModel._translationOverride`), translates every visible page of a single/dual spread and
  prefetches just beyond the visible range, and
  renders through `MangaTranslationOverlay` — sampled bubble colors, feathered covers, StaticLayout
  horizontal fitting and hand-shaped vertical glyphs (Android has no CoreText vertical shaping). The
  per-page translate button floats as a **sibling overlay above the pager**, not a pager child, so its
  hit test wins over the pager's tap-to-turn/long-press gestures.
- **Lists**: `PagedFeed` (`core/data/PagedFeed.kt`) is the one owner of page bookkeeping
  (reset / append / reload-window). Do not reintroduce ad-hoc paging in screens. Row writers are
  serialized per screen (one `Mutex`; the dashboard uses one per section feed) — a load-more that
  finds the rows busy must set a pending flag and be drained by the writer, not queue on the lock.
  In a ViewModel, declare every field the first load touches **above** `init`: `viewModelScope` runs
  on `Dispatchers.Main.immediate`, and a `combine` of `StateFlow`s can deliver its first value
  synchronously inside the constructor. On On My Device the `CatalogCache` seed returns without
  suspending (no cache namespace), so the load runs unbroken and a lock declared after `init` is
  still null (`Mutex.lock ... on a null object reference`, empty Library tab).
- **Change propagation**: `ContentChangeBus` merges local writes and SSE events; an open reader
  holds list refreshes and replays them on close. New event kinds need the section-mapping
  treatment (see `SseChangeParser` / `SseContentSync`) rather than a blanket reload.
- **EPUB progression resume and uploads**: opening restores the device baseline first and runs one remote
  check. Only a first load without a device position may restore automatically; a strictly newer,
  different and chapter-mappable remote locator is offered as Jump / Ignore, while failure, older or
  unmappable answers resume delivery without a retry loop. Checking and an unresolved offer hold only
  uploads, never the durable device write; accepting discards the replaced pending intent, ignoring
  re-stamps the chosen local position, and resolution replays that one book through `ProgressSyncService`.
  `EpubRepository.uploadProgression` is the single server-write boundary for both live reports and
  `ProgressSyncService` replay. It clamps fractions and snaps the outgoing
  chapter progression through `snapEpubProgressionForUpload`, fetching `/positions` when the reader
  cannot supply an index; the durable pending locator stays unsnapped for local resume. Replay must
  never call `reportProgressionResult`, because re-queueing changes the pending value and defeats the
  outer acknowledgement/discard. New reports use `EpubModifiedClock` so equal or backwards device-clock
  readings still produce strictly increasing `modified` values, and completion persists both
  `totalProgression = 1` and `PendingProgress.completed`.
- **EPUB bookmarks**: on servers advertising `epubBookmarks` (kmrs v0.27.6+) kmrs owns the list and
  the account-namespaced DataStore document is the reader's cache; Komga, older kmrs, Local Mode and
  incognito stay local-only. A write persists the row and its durable upsert/delete intent in one
  edit; `EpubBookmarkRepository` locks per book, seeds once (by id only), replays the queue and
  replaces the cache only when the book is seeded and the queue is empty. Acknowledgments compare the
  sent intent, so an in-flight reply never clears a newer local mutation, and SSE bookmark events only
  invalidate the open book — skipping those the cache already carries. Opening a book drains only that
  book, so startup, sign-in and returning to the foreground replay every seeded book with a queued
  write (`RootViewModel` session gate → `replayAllPending`).
- **State**: Compose + `StateFlow`, `collectAsStateWithLifecycle`. Per-tab state survives via the
  `SaveableStateProvider` in `AppRoot` — user choices on tab pages belong in `rememberSaveable`.
- **Cover deck**: `CoverDeck` (`ui/reader/ReaderCoverDeck.kt`) keeps all three slots composed at all
  times — idle neighbours sit at `alpha = 0`, they are never dropped — because composing them is what
  requests and decodes the neighbour pages before a turn; gating that on visibility (`if (visible)`,
  a lazy slot list) brings back the first-frame flash the iOS deck fixed. Only the front slot is
  interactive or exposed to accessibility (`LocalCoverSlotInteractive`, `clearAndSetSemantics`):
  Compose hit-tests a covered composable, so a live neighbour's end-page card would fire through the
  page on screen. Do not fix that with a touch consumer — consuming a change zeroes the deck's own
  drag deltas (see `fix(reader): hidden deck slots must not swallow the deck's own drags`).
- **Storage**: Room (`kmreader_cache.db` for disposable server caches, `kmreader_local.db` for the
  durable local catalog), DataStore (settings, session kind, cover stamps), WorkManager (downloads).

## UI conventions

- Monochrome Material 3: no brand color, no gradients, no invented variants.
- Phones get bottom navigation; tablets (≥840dp) a floating capsule; wide detail layout at ≥960dp
  with a golden-ratio info rail (`max(38.2%, 340dp)`).
- UI ships in **English and Simplified Chinese** — user-facing strings go in both locales.
- Comments are part of the style: non-obvious decisions carry a prose comment explaining *why*
  (often naming the iOS counterpart or the bug that motivated the shape). Keep them in English
  and update them when the code's behavior changes.

## Git conventions

- Branch work happens on feature branches; `main` releases are versioned by bumping
  `versionName`/`versionCode` in `app/build.gradle.kts` (the Release workflow publishes
  `v<versionName>`).
- Commit messages: **conventional prefix + lowercase summary + detailed prose body** explaining
  the root cause and the mechanism of the fix, e.g.
  `fix(covers): settle the stamp table before picking a cover cache key`. Look at
  `git log` before writing one; terse one-liners and AI attribution footers are not the style.
- `local.properties`, `keystore.properties`, and `*.jks` stay untracked. Log files
  (`build-*.log`) and temp fixture dirs are local build debris — don't commit them.

## Deliberately out of scope

Do not "helpfully" add these; they mirror the Apple app's scoping decisions: panel-split reading,
a CoreText EPUB engine, page-curl transitions, offline *browsing* of the
server library (downloads themselves are kept). Waifu2x page upscaling is implemented in the DIVINA
reader, and manga translation overlays are implemented (`core/mangatranslation`), so neither is out
of scope. Tracker/komf/stats features are capability-gated at runtime —
absent, not broken, on plain Komga.
