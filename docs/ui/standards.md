# UI standards and rules

How to build UI in this app so new screens look and behave like the existing ones. All UI is
Jetpack Compose + Material 3. A few older sites predate parts of this doc; `scripts/ui-audit.sh`
baselines those gaps (`scripts/ui-audit-baseline.tsv`) and ratchets them down.

## 1. Reuse before building

- Look in `app/src/main/kotlin/com/jtech/zemer/ui/component/` first. There are ready components for
  settings rows (`Preference.kt`), grouped settings cards (`Material3SettingsGroup.kt`), grouped
  menu / detail rows (`Material3MenuItem.kt`), dialogs (`Dialog.kt`, `*Dialog.kt`), bottom sheets
  (`BottomSheet*.kt`), menus (`NewMenuComponents.kt`), list items (`Items.kt`),
  icon buttons (`IconButton.kt`), chips (`ChipsRow.kt`), placeholders (`EmptyPlaceholder.kt`,
  `AppStateViews.kt`), and more.
- The onboarding radio-choice card is `ui/component/OnboardingChoiceCard.kt` — onboarding steps must
  use it, never a bespoke per-screen card (it carries the mandatory §11 focus treatment a copy forgets).
- Do not introduce a second component that duplicates one of these (settings rows use the
  `Preference.kt` widgets; grouped/separated rows use the section 11 components).
- **Componentize on every touch.** The moment you would write a *second* near-copy of a widget that
  already exists elsewhere, extract it into `ui/component/` (or reuse the existing one) and repoint
  every site in the same pass. In particular: the top-bar back button is `BackNavigationIcon` (`IconButton.kt`) or the
  whole back-only bar `BackTopAppBar` (`BackTopAppBar.kt`), the row 3-dot overflow is
  `MoreVertMenuButton`, and a plain `TopAppBar` action icon is `TopAppBarActionButton` — the last
  three in `IconButton.kt`. A discovery row that opens a menu for a mixed
  list of InnerTube `YTItem`s uses `ytItemMenu(item, …, isVideo)` (`ui/menu/YouTubeItemMenu.kt`) —
  the one `when (item) -> YouTube*Menu` dispatcher — instead of copy-pasting the per-type block.
- **Top bars are uniform via two shared sources** (`ui/component/`): the title goes through
  `AppBarTitle(text)` (bold `titleLarge`, single-line+ellipsis, matching Home) and the colors through
  `colors = zemerTopAppBarColors()` (`surfaceContainer`, which the pure-black scheme turns black, with
  `scrolledContainerColor == containerColor` so a bar never greys-out on scroll — the M3 default
  container is `surface`, scrolled `surfaceContainer`). `BackTopAppBar` bakes both in. The only exception
  is ArtistScreen's over-header transparent state. Do not hand-roll a title `Text` or omit `colors` on a new screen bar.
- **Never hand-build an id-bearing nav route.** `navController.navigate("artist/$id")` /
  `navigate("album/$id")` / `navigate("online_podcast/$id")` crashes when the id is blank (an empty id builds `"artist/"`, which matches
  no destination and throws). Use the null-safe `navigateToArtist(id)` /
  `navigateToAlbum(id)` / `navigateToPodcast(id)` in `ui/utils/AppNavigation.kt` — a blank id is a no-op, and the pure
  `artistRoute`/`albumRoute`/`podcastRoute` builders are unit-tested. Enforced by `R16-navroute` (baseline 0). Zemer
  routes with query params keep their builders (`zemerAlbumRoute`, `zemerPlaylistRoute`, `ZemerRoutes.kt`).
- **Resolve the Zemer repository through the one extension.** A leaf composable with no ViewModel that
  needs `ZemerSearchRepository` calls `context.zemerSearchRepository()` (the extension in
  `di/ZemerSearchRepositoryEntryPoint.kt`), never a hand-written
  `EntryPointAccessors.fromApplication(..., ZemerSearchRepositoryEntryPoint::class.java).zemerSearchRepository()`.
  Enforced by `R17-entrypoint` (UI-scoped, baseline 0). The `playback/queues/*` classes (outside `ui/`)
  use the same extension.
- **Never `runBlocking` on a UI path.** Blocking the main thread from a composable ANRs. Use a suspend
  function + `LaunchedEffect`/`rememberCoroutineScope`, or a `Flow` (`collectAsState`). The DataStore
  sync accessors (`dataStore[Key]`) are the documented exception and must run off the main thread.
  Enforced by `R18-runblocking` (UI-scoped, baseline 0). Deliberate blocking sites (ExoPlayer's
  synchronous `createDataSourceFactory`, download threads) live outside `ui/`.
- **Share a URL through the one helper.** `context.shareText(url)` (`extensions/ContextExt.kt`) over a
  hand-rolled `Intent(ACTION_SEND)` + `createChooser`. Keep `Tracker.action(SHARE, …)` and `onDismiss()`
  at the call site. Enforced by `R19-share` (baseline 0); the lyric-image `EXTRA_STREAM` share in
  `component/Lyrics.kt` is a different intent shape and is excluded.
- **Copy through the one helper.** `context.copyToClipboard(label, text, confirmationRes)`
  (`extensions/ContextExt.kt`) over a hand-rolled `ClipboardManager.setPrimaryClip(...)`; it also shows
  the confirmation toast (default "copied"; link copies pass `R.string.link_copied`). Enforced by
  `R20-clipboard` (baseline 0).
- **Toast through the one helper.** `context.toast(resId | text, long = false)`
  (`extensions/ContextExt.kt`) over a hand-rolled `Toast.makeText(...).show()`. Enforced by `R21-toast`
  (baseline 0).
- **System pickers through the one helper.** `context.launchPicker(launcher, input)`
  (`extensions/ContextExt.kt`) over a bare `launcher.launch(...)`, which crashes on a phone with no file,
  folder or image picker. Enforced by `R29-picker` (baseline 0).
- **Play/pause through `PlayerConnection.playPause()`.** A raw `player.togglePlayPause()` in UI code
  drives the LOCAL player, so while casting it resumes local audio on top of the cast. Enforced by
  `R27-playpause` (baseline 0).
- **A loading skeleton matches the content that replaces it and never renders on another tab.** Home's
  music-shaped shimmer is gated `homeTab == HomeContentTab.MUSIC` on the `val shouldShowShimmer` line;
  `R22-home-shimmer` (a positive assertion, not a ratchet) fails CI otherwise.
- Enforcement (ratcheting): `scripts/ui-audit.sh` rules `R14-backbtn` and `R15-morevert` fail CI on
  any *new* raw `R.drawable.arrow_back` / `R.drawable.more_vert` in a screen — build the back button
  and the overflow menu from the shared components instead. The existing hand-rolls are baselined in
  `scripts/ui-audit-baseline.tsv` (burn them down when you touch the screen; a state-branching nav
  icon that legitimately flips to `close` in selection mode stays baselined).
  The remaining reuse rules here (the other shared components, the `Material3SettingsGroup` settings
  cards, the `.focusable()` D-pad treatment) are not greppable and stay a code-review gate.

## 2. Settings screens

Every settings screen is a `@Composable fun XxxSettings(navController: NavController,
scrollBehavior: TopAppBarScrollBehavior)` annotated `@OptIn(ExperimentalMaterial3Api::class)`;
stateful screens add a third `viewModel: XxxViewModel = hiltViewModel()` parameter (the pattern of
`BackupAndRestore`, `ContentSettings`).

Every row run renders through `SettingsCardGroup` (`ui/component/SettingsCardGroup.kt`) — the
per-item CARD stack (position-shaped corners via the unit-tested `settingsCardCorners`, one shared
geometry with `Material3SettingsGroup`/`Material3MenuItem`). The rows stay the ordinary preference
composables below, passed as slots; conditional rows are CONDITIONALLY INCLUDED (`buildList` /
`listOfNotNull`) — never an always-present `AnimatedVisibility` slot, which leaves a phantom
zero-height card in the stack. Section-scoped info content (captions, usage bars) goes in the
group's `headerContent` slot; dialogs and non-row content stay outside the group. Screens whose
column already applies horizontal padding pass `horizontalPadding = 0.dp`. Column-based settings
screens lead with `Spacer(Modifier.height(SettingsScreenTopSpacing))` under the top bar (a few
bespoke screens — `AboutScreen`, `AndroidAutoSettings`, `ButtonSetupScreen`, `LogViewerScreen`,
`ThemeScreen` — currently deviate).

Skeleton:

```kotlin
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExampleSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val (enabled, onEnabledChange) = rememberPreference(ExampleKey, defaultValue = true)

    Column(
        Modifier
            .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(Modifier.height(SettingsScreenTopSpacing))

        SettingsCardGroup(
            title = stringResource(R.string.example_group),
            rows = listOf(
                {
                    SwitchPreference(
                        title = { Text(stringResource(R.string.example_toggle)) },
                        description = stringResource(R.string.example_toggle_desc),
                        icon = { Icon(painterResource(R.drawable.example), null) },
                        checked = enabled,
                        onCheckedChange = onEnabledChange,
                    )
                },
            ),
        )
    }

    BackTopAppBar(
        title = { AppBarTitle(stringResource(R.string.example_title)) },
        navController = navController,
        scrollBehavior = scrollBehavior,
    )
}
```

A screen that needs extra actions or custom focus wiring on the back button uses a plain
`TopAppBar` with the shared pieces instead (the pattern of `AppearanceSettings`):

```kotlin
    TopAppBar(
        title = { AppBarTitle(stringResource(R.string.example_title)) },
        navigationIcon = { BackNavigationIcon(navController) },
        scrollBehavior = scrollBehavior,
        colors = zemerTopAppBarColors(),
    )
```

Rules:

- Body is a scrollable `Column` (`verticalScroll(rememberScrollState())`) padded with
  `windowInsetsPadding(LocalPlayerAwareWindowInsets.current)`. Use a `LazyColumn` instead only when
  the screen contains a dynamic or reorderable list (see section 6) — never nest a `LazyColumn`
  inside a `verticalScroll` `Column`.
- The top bar is emitted after the body (it draws over the top) and is given the passed
  `scrollBehavior`. Its back button is the shared `BackNavigationIcon(navController)` (tap =
  `navigateUp`, long-press = `backToMain`) — baked into `BackTopAppBar`; never hand-roll the
  `arrow_back` `IconButton` (ratcheted by `R14-backbtn`).
- Group separation comes from the group title (`SettingsCardGroup`'s `title`, a `PreferenceGroupTitle`
  with its own padding). Do not insert arbitrary `Spacer` heights between groups.

## 3. Settings widgets (`ui/component/Preference.kt`)

Use these; do not hand-roll equivalents.

| Component | Use for |
| --- | --- |
| `PreferenceGroupTitle(title)` | Section header. Renders an uppercase `labelLarge` in `primary`. |
| `PreferenceEntry(title, description?, icon?, trailingContent?, onClick?, isEnabled?, contentPadding)` | Generic clickable row; the base for everything below. Use directly when you need a custom trailing control (e.g. a drag handle + switch) or a row that opens a dialog. `contentPadding` defaults to `PreferenceEntryDefaults.contentPadding`; rows inside a dialog list pass `compactContentPadding` — tighten a row through it, never by forking the row. |
| `SwitchPreference(title, description?, icon?, checked, onCheckedChange, isEnabled?, contentPadding)` | Boolean toggle row. The thumb shows `check`/`close` icons automatically. Same `contentPadding` knob. |
| `ListPreference(...)` / `EnumListPreference(...)` | A row that shows the current value and opens a single-choice radio list dialog (the enum variant derives the entries from an `Enum`). Use instead of hand-rolling the row + `showDialog` + `ListDialog`. |
| `EditTextPreference(...)` | A row showing the current text that opens a `TextFieldDialog` to edit it. |
| `SliderPreference(...)` | A row showing the current value that opens a slider dialog (`ActionPromptDialog`, with Reset). |

- `title` is `@Composable () -> Unit` (usually `{ Text(stringResource(...)) }`); `description` is a
  plain `String?`; `icon` is `{ Icon(painterResource(R.drawable.x), null) }`.
- A row that opens a chooser is a `PreferenceEntry` whose `description` shows the current value and
  whose `onClick` sets a `showDialog` state (see section 7).

## 4. Preferences and state

- Read/write DataStore preferences with `rememberPreference(key, defaultValue)`; it returns a
  `(value, setter)` pair.
- Declare keys in `com.jtech.zemer.constants.PreferenceKeys` (`booleanPreferencesKey`,
  `stringPreferencesKey`, etc.).
- If a default-off feature must behave as off when the key is unset, gate the consumer on
  `!= true`, not `== false` (an unset key reads as null).
- Persist on discrete actions (a toggle) or at the end of a continuous gesture (a drag), not on
  every intermediate frame. Keep a local working copy for in-progress gestures and write once when
  it settles.

## 5. Strings (localization)

- Add new user-facing strings to the default-English files — both
  `app/src/main/res/values/strings.xml` and `app/src/main/res/values/metrolist_strings.xml` are
  editable.
- Never edit the translated files under `app/src/main/res/values-iw/` — other locales are managed
  separately.
- No hardcoded user-facing text in Kotlin; always `stringResource(R.string.x)` (or
  `context.getString(...)` in non-composable contexts: toasts, notifications, clipboard labels,
  queue titles built in click handlers — hoist a `val` from `stringResource` when the value is
  needed inside a lambda). Technical identifiers shown verbatim (client names, animation labels,
  URL parameters, pure-format strings like `"${'$'}{progress}%"`) may be literals.
- To localize a display label that lives on an enum/constant (e.g. `DensityScale`), give it a
  `@StringRes labelRes: Int` and resolve `stringResource(it.labelRes)` at the call site, rather
  than holding the English text on the enum.
- Enforcement: `scripts/ui-audit.sh` fails CI on any new hardcoded user-facing string under `ui/`
  (R5-hardcoded, baseline zero). The check is a multi-line-aware scanner
  (`scripts/ui-strings-scan.py`), not a line grep, so it also catches a literal that sits on a
  different line from its `Text(`/`text =`/`Toast`/`section =`.

## 6. Lists and reordering

- Static content: a `Column` (see section 2).
- Dynamic or long content: a `LazyColumn` that is the screen's single scroll container. Put the
  non-list parts in `item { }` blocks and the list in `items(...) { }` so there is exactly one
  scrollable. Do not give a `LazyColumn` a hardcoded pixel height to embed it in a `Column`.
- Reordering uses `sh.calvin.reorderable` (`rememberReorderableLazyListState`, `ReorderableItem`,
  `draggableHandle`/`longPressDraggableHandle`). Map moves by stable item `key`, not lazy index, and persist
  the new order once the drag ends (the handle's `onDragStopped`, or `isAnyItemDragging` turning false),
  not on every move.
- For a drag-to-reorder list of named entries use the shared `ReorderableList`
  (`ui/component/ReorderableList.kt`; every row is the shared `PreferenceEntry`, so it is D-pad
  focusable), and draw any drag handle with `ReorderDragHandle` from the same file — never
  hand-roll a `drag_handle` icon or a reorder row.

## 7. Dialogs

- Use the app's `Dialog.kt` helpers (`DefaultDialog`, `ListDialog`, `TextFieldDialog`,
  `ActionPromptDialog`) — never raw Material 3 `AlertDialog`/`BasicAlertDialog`. The helpers use
  `AlertDialogDefaults.containerColor` (`surfaceContainerHigh`), which the theme's pure-black scheme
  deliberately leaves unchanged, so dialogs stay visible on the black canvas in AMOLED mode — do not
  thread a pureBlack parameter or hardcode a color.
- The bare compose `Dialog` primitive is reserved for non-modal custom containers; the current
  cases are `AccountSettingsDialog` (full-screen scrim with a top-anchored panel) and
  `MainActivity`'s shared-song panel. Anything
  shaped like a modal dialog goes through the helpers.
- In `buttons`, Cancel comes first and the affirmative action last (matching M3's
  dismiss-then-confirm order). A pick-and-close list puts only Cancel there.
- `DefaultDialog` content defaults to `bodyMedium` (matching M3 `AlertDialog`); only set a style
  when you want something else. Use `horizontalAlignment = Alignment.Start` for prose dialogs.
  (`TextFieldDialog` overrides its inputs back to `bodyLarge`, the M3 text-field size.)
- `DefaultDialog` caps its height and gives the body a bounded weight, so tall content can't push
  the buttons off-screen and a scrollable/lazy child (e.g. a `LazyColumn` of options) is measured
  with a finite height instead of crashing. Content that can overflow should still bring its own
  `verticalScroll`/`LazyColumn` — the cap bounds it, it does not scroll for you.
- Enforcement: `scripts/ui-audit.sh` fails CI on any new raw `AlertDialog(`/`BasicAlertDialog(`
  under `ui/` outside `component/Dialog.kt` (ratcheted like Rule 8, baseline currently zero).

## 8. Theme and color

- Colors come from `MaterialTheme.colorScheme` roles; never hardcode hex. Common usage in this app:
  - `primary` — group titles, emphasis.
  - `onSurfaceVariant` — secondary/hint text, inactive icons.
  - `secondaryContainer` / `onSecondaryContainer` — chips and soft pills.
  - `surface` / `surfaceVariant` — backgrounds and subtle containers.
- Typography comes from `MaterialTheme.typography` (`Type.kt`); do not set raw font sizes. Hints and
  secondary text are `bodyMedium`/`bodySmall` in `onSurfaceVariant`.
- Theme setup lives in `ui/theme/` (`Theme.kt`, `Type.kt`); dynamic/player colors in
  `PlayerColorExtractor.kt`.
- Player background (blur / gradient): the full player and the mini player share one source of truth
  in `ui/player/PlayerBackground.kt`. Read **`PlayerBackgroundStyle.effective()`** (not the raw
  preference) for every render decision — it downgrades BLUR to DEFAULT below Android 12, where the
  `RenderEffect` blur is a no-op (a raw BLUR there shows bright artwork under light text). Hide BLUR
  from the settings list when `isBlurSupported` is false. Extract gradient colors only through
  **`rememberPlayerGradient(...)`** (one shared, bounded, deduped cache) and build the gradient stops
  only through **`playerGradientStops(colors)`** — never hand-roll a Palette extraction or a stop
  array per surface. Use **light (white) content only when the dark backdrop is actually painted**
  (blur needs a `thumbnailUrl`, gradient needs non-empty colors); otherwise keep the solid
  `surfaceContainer` with theme-colored text, or white text lands on the light screen behind a
  not-yet-painted backdrop. The status-bar `DisposableEffect` must key on **expansion** too and force
  light icons only while the sheet is expanded — a collapsed/floating player follows the theme.
- Enforcement: `scripts/ui-audit.sh` (ratcheting) fails CI on *new* raw `fontSize = N.sp`,
  `Color(0x..)`, or `Modifier.blur(` (R12 — route player blur through the effective style) under
  `ui/` (outside `theme/`); the current known cases are baselined in `scripts/ui-audit-baseline.tsv`
  and can only shrink (run `--update` after fixing some). The only fixed colors/sizes still baselined
  are the lyric-image *export* (`LyricsImageCard.kt`, `Lyrics.kt` — a shareable bitmap, not themed
  UI). Palette/color-picker swatches live in `ui/theme/`, which is exempt. AMOLED pure-black comes
  from the scheme, never a hex.
- **Material 3 Expressive — prefer it when a fitting component exists.** The app stays on standard
  `MaterialTheme` (never a global `MaterialExpressiveTheme` / `MotionScheme.expressive()` swap), but
  adopts individual **Material 3 Expressive** components behind a per-site
  `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`. When adding or replacing a UI element and an
  Expressive equivalent fits, prefer it — always through a SHARED wrapper so the experimental opt-in
  lives in one place: `ZemerLoadingIndicator` (the CONTAINED content/section spinner — video buffering,
  section loads; ratcheted **R25**), `MediaLoadingSpinner` (the BARE over-media / card tap-to-play
  spinner; ratcheted **R26**) and its sibling `PullRefreshLoadingIndicator` (pull-to-refresh), `CarouselHeroFrame` + `HeroTitleOverlay` (full-bleed carousel
  heroes), the filter-chip `TonalToggleButton`, `MaterialShapes`, and the `rememberPopScale` /
  `rememberActivationPopScale` motion helpers. Never add a per-tap press-bounce to the shared
  `GridItem` / `ListItem` (it also fires when a touch starts a scroll). Stays standard on purpose:
  tiny in-button and determinate spinners (`CircularProgressIndicator`), and springiness added
  per-interaction rather than by a theme.

## 9. Icons

- Vector drawables in `app/src/main/res/drawable/`, referenced with `painterResource(R.drawable.x)`.
- Switch thumbs use `check`/`close`; the back arrow is `arrow_back`. Reuse existing drawables before
  adding new ones.

## 10. Documentation

- No emojis in `docs/`. Prefer plain ASCII arrows like `->` over decorative glyphs.
- Keep this file in sync when a shared UI convention changes.

## 11. Grouped lists, menus and detail sheets

For label/value or action rows grouped into sections, reuse one of these — do not hand-roll a card
per row or a parallel group widget:

- `Material3SettingsGroup(title, items)` + `Material3SettingsItem` (`Material3SettingsGroup.kt`) —
  each item rendered as its own card (position-shaped corners via `settingsCardShape`, the same
  geometry as `SettingsCardGroup`), no dividers. The icon is a
  `Painter` and is rendered inside a tinted-primary chip by the component. This is the **settings**
  idiom (the settings hub uses it).
- `Material3MenuGroup(items)` + `Material3MenuItemData` (`Material3MenuItem.kt`) — each item is its
  own card, 4dp apart, with adaptive corner radii (rounded outer ends, lightly-rounded middles):
  the "expressive" separated-list look, built from standard M3 `Card`s (not the Material 3
  Expressive library). The icon is a `@Composable` slot, so the caller controls it: render it bare
  for a flat menu (e.g. `PlayerMenu`), or wrap it in a 40dp `RoundedCornerShape(12.dp)` box tinted
  `primary @ 0.1` with the icon tinted `primary @ 0.9` for the richer chipped look (e.g. the
  song-details sheet, `ShowMediaInfo`). Per-item `cardColors` carry a destructive/emphasis color.

Rules for these and any new row component:

- **D-pad (non-negotiable):** the row must be `.focusable()` with an animated focus background +
  border (upstream Metrolist rows omit it). For a bespoke clickable row/card
  outside the shared group components, apply `Modifier.focusBorder()` (`FocusBorder.kt`) — the single
  source of truth for that treatment — placed **before** `.clickable {}` in the chain so the ripple
  is clipped (`Material3MenuItemRow` / `Material3SettingsItemRow` inline the same effect).
- **Focus visuals are key-input-only.** Every focus ring/border/fill is gated on
  `focusVisualsEnabled()` (`FocusBorder.kt` — `LocalInputModeManager` in Keyboard mode), so touch
  users never see them; `focusBorder()` gates itself, a hand-rolled visual must apply the same
  check (ratcheted by **R23-focusgate**, baseline 0). Programmatic **initial-focus grabs** go
  through the shared `RequestInitialDpadFocus(requester)` (`FocusBorder.kt`) — it skips touch
  sessions (a focused M3 component paints its own focus pill even in touch mode) AND re-arms when
  the input mode flips to keys, so a screen opened by touch still gets its curated first focus the
  moment a D-pad is used. Hand-rolled grabs are ratcheted by **R24-initialfocus** (baseline 0).
  Functional focus (text fields opening the keyboard, key-event-driven moves, the cast volume-key
  seed) is NEVER gated.
- **Never add `.focusable()` to a `TextField`/`BasicTextField`.** It is already focusable; a stray
  `.focusable()` after `.focusRequester(fr)` binds `fr` to that wrapper node instead of the text
  editor, so `fr.requestFocus()` (e.g. auto-focusing the search field) gains focus but never starts
  text input and the soft keyboard stays hidden. Attach `.focusRequester(fr)` directly to the field.
- The rows provide `titleMedium` for the title; `Material3MenuItem` also provides
  `bodyMedium`/`onSurfaceVariant` for the description. To shrink text (e.g. dense detail rows), pass an explicit `style` on your `Text` —
  it overrides the row default — rather than editing the component.
- Localize every label and format numbers with `numberFormatter` (locale grouping separator — do
  not force a separator).
- Enforcement: `scripts/ui-audit.sh` (ratcheting, rule `R11-menu`) fails CI on any *new* raw
  `ListItem(` under `ui/menu/` — a grouped action menu must be built from `Material3MenuGroup` /
  `Material3MenuItemData`, not raw `ListItem` rows. The check is scoped to `ui/menu/` (a raw
  `ListItem` is fine for a plain song list elsewhere) and the legit dialog / data-list / header
  `ListItem`s that remain in menu files are baselined in `scripts/ui-audit-baseline.tsv`; the count
  can only shrink. If a genuine dialog/data-list `ListItem` is added, record it with `--update`.
- Common menu dialogs are shared, not re-implemented per menu: `SelectArtistDialog` (the
  multi-artist picker), `AlreadyInPlaylistDialog`, `ConfirmDialog` (the one Cancel/OK
  confirmation) and `RemoveDownloadConfirmDialog` (`MenuDialogs.kt`). Reuse them rather than
  hand-rolling a `ListDialog` copy.
- **Bottom-sheet menus must stay scrollable.** Every menu shown via `LocalMenuState.show { … }` is
  hosted in the full-height `ModalBottomSheet` of `BottomSheetMenu.kt`, with the menu's own
  `LazyColumn` as the single scroll container. Leave that `LazyColumn` user-scrollable (the default)
  and let its `contentPadding` carry the bottom `WindowInsets.systemBars` inset — do **not** gate
  scrolling on orientation/screen (e.g. `userScrollEnabled = !isPortrait`): on shorter screens,
  larger font/display scale or with a gesture nav bar the bottom items become unreachable.

## 12. Download state (one source of truth)

Download/progress state is computed in exactly one place and read everywhere — never re-derived per
surface, so every row, menu and header agrees.

- The rule lives in `playback/DownloadStateResolver.kt` (pure, unit-tested): a song is **DOWNLOADED**
  when the persisted `SongEntity.isDownloaded` flag is set **OR** the live MediaStore state is
  `COMPLETED`, **DOWNLOADING** when the live state is `QUEUED`/`DOWNLOADING`, else **NOT_DOWNLOADED**;
  `aggregateSongs` / `aggregateProgress` extend that to a collection. The persisted flag is the only
  thing that survives a process restart — the live `MediaStoreDownloadManager.downloadStates` map is
  in-memory — so reading the live map *alone* is the bug that makes downloads "vanish" after relaunch.
- The UI reads it through `ui/component/DownloadStatusUi.kt`: `rememberSongDownloadStatus`,
  `rememberAggregateDownloadStatus`/`…Progress`, the `DownloadStatusIcon` badge, `SongDownloadBadge`
  (the default song-row badge) and `AggregateDownloadButton` (the album/playlist header control, with
  the D-pad focus border + determinate progress).
- Menu rows are built by one decision (`playback/DownloadMenuLogic.kt`, unit-tested) + one builder
  (`ui/menu/DownloadMenuItems.kt` `downloadMenuItem(...)`). Tapping a download row **never dismisses
  the menu** — it animates Download → progress ring + "%" → Remove in place. Videos are handled by the
  same path (`DownloadRowKind.DOWNLOAD_VIDEO`, hidden when videos are blocked).
- **A collection never gets a FAILED/retry row.** `collectionRow` returns only REMOVE / DOWNLOADING /
  DOWNLOAD — a failed member leaves the aggregate NOT_DOWNLOADED, so the collection offers DOWNLOAD
  (which re-enqueues just the missing members = retry) and is removable once complete. A collection
  "retry" row is a dead end (it hides Download *and* Remove and re-fails the dead track forever). Only
  single songs get a FAILED row (`songRow`).
- **Async/online collection menus (album / playlist / multi-select) read ONE resolved list for every
  action.** Resolve/fetch the tracks at click time (fetch-if-empty), then Download, Remove **and** the
  aggregate status all iterate that *same* resolved list — never the original (possibly-empty) `songs`
  prop (a Remove that loops the empty prop removes nothing). For online items: aggregate via `aggregateByIds` (+ a
  persisted-downloaded id set) so progress shows without Room entities, and on Download **persist each
  item then download** (`database.insert`/`transaction { insert }` then `database.song(id).first()`) —
  a bare lookup of a not-yet-persisted id no-ops, so the first tap appears to do nothing.
- **Manager invariants** (`MediaStoreDownloadManager`; no Robolectric, so verified by code review + on-device):
  `markSongAsDownloaded` bases the row on the **existing** DB row and overwrites only download columns
  (never clobber `liked`/`inLibrary` with a caller's stale `Song`); `performDownload` backfills
  `duration` **and** `thumbnailUrl` from the playback response; the per-download video bitrate is
  cleared only on success/cancel/delete (never on a failed attempt, so retry keeps the chosen quality).
- The legacy ExoPlayer `DownloadUtil.downloads` / `getDownload()` map is dead for status. **Do not read
  it, and do not hand-roll an `Icon.Download(`.** Enforcement:
  `scripts/ui-audit.sh` rule `R13-download` (baselined at zero) fails CI on any new
  `downloadUtil.downloads`, `.getDownload(` or `Icon.Download(` under `ui/`.

## 13. Right-to-left (Hebrew)

The manifest sets `supportsRtl`, so a Hebrew phone (or the app language set to Hebrew) mirrors the whole UI. A
left-to-right phone must look exactly as before: every rule below is a no-op there.

- **Mirror by default, with start/end, never left/right.** Padding, alignment and arrangement in start/end terms
  mirror themselves; arrow icons that point "forward" or "back" carry `android:autoMirrored="true"`.
- **Time stays left to right.** The transport row, the seek bar, the episode skip controls, the artwork swipe and
  fullscreen video run in `LtrLayout` (`ui/utils/RtlLayout.kt`), as every player does. So does the home-screen
  widget's transport and seek row (`MusicWidget.LtrRow`; the launcher's direction is the phone's, read from
  `Resources.getSystem()`, not the app's).
- **Each text reads in its own direction.** The right-to-left type scale (`ui/theme/Type.kt` `rightToLeft()`) sets
  `TextDirection.ContentOrRtl` and a right edge, so an English title keeps its order and lines up with the rest. A
  field the user types in uses `TextStyle.typed()` instead, so typed English starts on the left.
- **A scrolling text** (`basicMarquee`, `gentleMarquee`) is wrapped in `MarqueeDirection(text)`, or an English title
  opens on its last words.
- **Mixed lines:** `joinByBullet` isolates each part on a right-to-left phone; a number or size beside Hebrew in a
  string resource goes inside `\u2066…\u2069` isolates.
- **Raw horizontal offsets** (slide transitions, the status cube, swipe thresholds) are physical: multiply by
  `LayoutDirection.sign`, and decide a swipe or tap side with the layout direction (`isStatusBackTap`).
- **No hardcoded English** reaches the screen: server section titles go through `sectionHeading`, status dates
  through `postedAtLabel`.
