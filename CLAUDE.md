# Viewer for Penpot (Android) — working notes for Claude

The Android version of **Viewer for Penpot**, a native client for browsing, reviewing and
commenting on Penpot design files. Goal: everything the iOS app does (decided 2026-12-01),
in Kotlin with Jetpack Compose.

## The iOS app is the reference

`~/DEV/iOS/penpot-ios` (public: github.com/girafic/penpot-ios) is the finished
app this one ports. **Before porting a feature, read its `CLAUDE.md`**: it records every
Penpot API gotcha, renderer trap and design decision, each verified the hard way. Port the
behavior faithfully, and port the matching iOS tests (`Tests/*.swift`) with it.

## Name, identity, repo

- Store name **"Viewer for Penpot"**, launcher label **"Viewer"**, application ID
  `io.github.girafic.viewerforpenpot` (the iOS bundle ID; never `app.penpot.*`). Own icon
  (the eye drawn as a vector path, see the iOS notes); Penpot's logo only where Penpot
  shows it (the default team's avatar). "Penpot" is Kaleidos' trademark; the app is
  unofficial.
- Public repo (to be `girafic/penpot-android`, MIT). Commit only as
  `girafic <1187276+girafic@users.noreply.github.com>` (repo-local config); never the
  user's real name, email or domain in code, tests, docs or commits. No signing keys,
  keystore passwords or demo-account credentials in the repo.
- No links to Penpot's subscription, billing or pricing pages.

## Modules

- **`core`** — plain Kotlin on the JVM, no Android: the API client (`net/`), the models
  (`model/`) and every port of the iOS app's logic that needs no screen (SVG writer,
  Inspect CSS, prototype model, pins, links, tokens, search). Tested with JUnit 4 and
  OkHttp's MockWebServer. Builds and tests without the Android SDK.
- **`app`** — the Android app (Compose). Included only when an SDK is configured
  (`ANDROID_HOME` or `sdk.dir` in `local.properties`), see `settings.gradle.kts`.

Package root `io.github.girafic.viewerforpenpot` in both. In `app`:
- `ViewerApp` (the `Application`): the shared `OkHttpClient` (its `SessionCookieJar`, a
  50 MB HTTP cache, 120 s read timeout for `get-file`), `AppSettings`, `AccountStore`,
  `AppState`, Coil's image loader on the same client (avatars and thumbnails need the
  session).
- `AppState`: the iOS `AppState` (phase, client, profile, accounts; bootstrap validates
  with `get-teams`, never `get-profile`; switch, logout with or without local data).
  Compose state, changed on the main thread.
- `data/`: `SecretStore` (AES-GCM key in the Android Keystore: the iOS Keychain),
  `AccountStore` (the iOS `SessionStore`), `SessionCookieJar` (only the active account's
  `auth-token`; secure only over https), `AppSettings` (appearance; the language is the
  per-app locale through AppCompat, so `MainActivity` is an `AppCompatActivity`).
- `ui/`: `RootScreen` (phase → `AuthFlow` or `DashboardFlow`, keyed on the account),
  `auth/`, `dashboard/` (navigation-compose with `@Serializable` routes), `components/`
  (the design system), `theme/` (`PenpotColors`, `PenpotTheme`, Work Sans `TextRole`s),
  `ErrorMessages.kt` (a `PenpotError` in words).

Screens that load hold their state in a `ViewModel` (survives rotation), as Compose
`mutableStateOf`.

## Design system (`ui/components`): use these, don't hand-roll

The iOS app's, verified against Penpot's CSS (see its CLAUDE.md for the evidence):
`PenpotScaffold` (page color, top bar with optional subtitle), `PenpotCard` /
`PenpotCardRow` / `PenpotCardDivider`, `PenpotField` (no border at rest, 1dp accent border
on focus, label in the foreground color), `PenpotPasswordField` (every password input:
Penpot's eye shows and hides what was typed), `PenpotButton` (`ButtonRole` Primary, Secondary,
Ghost, Link, Destructive; filled roles uppercase at display time), `PenpotSwitch`
(Penpot's 30×18 switch ×1.2, not Material's), `PenpotSegmentedPicker`, `PenpotMenuPicker`,
`PencilLoader` / `LoadingView` / `EmptyStateView` / `ErrorStateView`, `PenpotAvatar`,
`PenpotIcon` with `AppIcon`. 8dp radius everywhere. Small titles are centred (iOS centres
its inline titles); the dashboard's avatar leads, its actions trail. **No Material icons**: every icon is
Penpot's, from `Scripts/fetch-penpot-icons.py` (Penpot's SVGs → vector drawables, the iOS
script's normalization) and `Scripts/penpot-icons-extra/`. The script writes path data
with every number apart: SVG lets an arc's flags run together (`0 01-.6`), which Android's
path parser reads as one number, and the comments icon came out broken. `penpot_logo` only for the
default team's avatar. The launcher icon is adaptive (`mipmap-anydpi`), drawn from the iOS
icon's SVG (`~/DEV/viewer-for-penpot-promo/icon-source/round5-gradient/icon-g2.svg`, outside the repos), with a monochrome layer.

## Strings

`Scripts/import-ios-strings.py` turns the iOS catalog into `values*/strings.xml` (34
languages, plurals, `locales_config.xml`, `languages.xml`) and writes
`Scripts/strings-index.tsv` (resource name → English text): look a string's name up
there. Names are the English text in snake case, placeholders as `x`
(`Saved %@ · %@` → `saved_x_x`). Never edit the generated files; re-run the script after
the iOS catalog changes, and check that it only adds lines: a new key that sorts before an
existing one of the same snake case (`Export Board` before `Export board`) takes its name,
and the code then shows the wrong text. Strings of iOS-only features (Shortcuts' App
Intents) are in the script's `IOS_ONLY` and never become resources. Strings only Android needs go in `values/strings_android.xml`
and need translating into the 34 languages too (Penpot's terminology, German "Sie").
All of them are translated (AI, no native review; `back` is Penpot's `labels.back`). One
is the iOS string with "iOS" made "Android" (`…_android`), derived from the catalog's
translations.

## Conventions

- JSON: `PenpotJson` (unknown keys ignored, no naming strategy: responses are camelCase
  and hold maps keyed by UUIDs). Request params are kebab-case, built from maps
  (`jsonOf`). Simple API types are `@Serializable` with nullable fields; page and shape
  data are decoded by hand from `JsonObject` (`PenpotPage.decode`), defensively: one odd
  field must never sink a whole file, as in the iOS app's `try?` per field.
- **No sign-in with Google, GitHub, GitLab or OpenID** (why: the iOS notes). Such an account
  has no password until Penpot's recovery gives it one, so the login form says that where the
  server offers these services (`ServerAuthConfig.signInServices`), and a login refused with
  `account-without-password` leads to `RecoveryScreen` ("Set a password"). `AuthFlow` keeps
  the login form's state while another of its screens is open (`SaveableStateProvider`).
- **Large files stream** (`model/FileStream`). A design system's `get-file` is hundreds of
  MB of JSON (Carbon: 217 MB, 121,000 shapes); read as one string and one `JsonElement`
  tree it ran out of heap (`OutOfMemoryError` opening Carbon, at 192 MB) where iOS coped.
  `fileOutline` reads the response as it arrives, off the main thread: one shape is a tree
  at a time, each page is kept as a `PageEntry.Digest` (summary, search entries, main
  copies' rects), the library parts stay JSON, the rest is skipped. A pointer page fails
  the stream; the file is then fetched again and read whole. Single pages
  (`FileStream.page`, `get-page`, offline, live) and the renderer's plain values
  (`parsePlainJson`, a page's `objects` shape by shape) read the same way. Drawing a board
  still needs its whole page, so the app has `largeHeap` (Carbon's 21 MB Date picker page
  peaked at 329 MB); the 45 MB Dropdown page may still not fit on every phone.
- **Board renders are cached only whole** (`render/`). An image whose connection breaks off
  still lets the page finish loading, and Chromium draws what came (a PNG's top rows, an
  interlaced one blurred). So the renderer notes image `error`s from the document's start,
  loads the board once more where one of the server's images failed without a 4xx, and
  doesn't cache a board still missing one (`BoardRenderer.CHECK_SCRIPT`). The cache names a
  PNG only once `compress` succeeded and reads with `ImageDecoder`, which refuses a file
  cut short: `BitmapFactory` showed one as the board down to the middle of an image and
  blank below, for good. Fonts and images from other hosts don't hold the cache: where they
  can't be reached, they mostly never can. Reproduced on `Release_Test` with a proxy
  between `adb reverse` and the devenv that cuts large answers.
- **Boards are captured by the GPU** (Android 10 and later, `BoardRenderer.captureByGPU`). The
  software draw (`webView.draw(Canvas(bitmap))`) rasters the whole document again on the main
  thread, and `feMorphology` (a shadow's spread) costs there in proportion to its radius in
  pixels: Plants-app's "Onboarding" (two shadows with spread 20 at 3.8×) took 8.6 s and froze
  the app into an ANR; without the spread it took 0.5 s. The web view, laid out in the window,
  rasters on the GPU anyway, but only what is on or near the window: so it takes the window's
  size (in whole CSS pixels), the document scrolls through it piece by piece, and each piece is
  the web view drawn into a `RenderNode` with its own `HardwareRenderer` into an `ImageReader`
  (0.6 s for that board). Traps: the parent applies a view's scroll when it draws it, so the
  capture translates by `scrollX/Y` itself; a scroll shows in the web view's frame only after
  the window drew it (visual state, then two frames); a piece goes where the page actually
  scrolled to (the last one ends at the document's end); the renderer must not be opaque, or
  boards without a fill turn black. Where the GPU gives nothing (Android 9, the window in the
  background, a timeout) the software draw takes over. Tried and dropped: drawing in strips
  (the blur and spread are computed again for every strip, 20 s in all), a spread as an
  `feBlend lighten` chain (Chromium can't serialize the GPU ops) and as blur plus threshold
  (fast, but a translucent shape's shadow comes out opaque and large radii fall short).
- **Zoomed pages differ between WebViews.** Boards and layout probes are loaded with a CSS
  `zoom` on `html` (design units to the phone's pixels). `getBoundingClientRect` answers in
  the page's own units in older WebViews (145) and in zoomed ones in newer (seen with 159,
  which came by itself through the Play Store), where boards with unmeasured texts were
  pushed together: `LAYOUT_SCRIPT` measures a 1000 px ruler and divides. And a page wider than
  its web view is scaled up along with the view when that grows (probe at 1024 px, board at
  3200): three times as large, cut off. So every document fixes its scale
  (`BoardRenderer.FIXED_SCALE`, counts only with `useWideViewPort`), and `awaitSize` checks it.
  Test renders with both: `adb shell pm uninstall-system-updates com.google.android.webview`
  gives the emulator its old one back.
- `get-*` commands are GETs (params in the query); everything else is a POST, or 405.
- Penpot 2.20 requires `file-id` with `update-file-snapshot` and `delete-file-snapshot`; older
  servers ignore it (open schemas). Sent, and left out once on a 400 `params-validation`
  naming it (`snapshotMutation`, as in the iOS app). The iOS repo's CLAUDE.md has the other
  2.20 API notes.
- A version opens read-only from the versions sheet (`VersionPreview`, Penpot's "Preview
  version"): `get-file-snapshot` (≥ 2.16) → `FileVersion`, its boards drawn on the device
  through `RenderContext.version` (cached as `<file>@<snapshot>`, revision 0), marked by
  `VersionComparison` against `get-page` now (the live changes' fingerprints), and a board
  opens the before/after comparison (`VersionCompare`, its boards placed by
  `core/model/VersionCompareLayout`: on a wide screen whole and centred): the divider, the board now over the
  version at the slider's opacity ("Overlay"), or "Differences" (`core/model/VersionDifferences`:
  both bitmaps drawn over white at one scale, a pixel where a channel differs by more than 40
  marked `$pink-400`, the rest the board now faded). As in the iOS app. A version is as big
  as the file (Carbon: 217 MB): read whole into a JSON tree, a slimmed 39 MB Carbon took
  292 MB of heap. So it streams to a file (`PenpotClient.download`, `cacheDir/versions`,
  one at a time, removed by `FileVersion.close`), is mapped, walked once for each page's
  byte range (`JSONScanner`), and a page is decoded when it is shown (`summary`,
  `fingerprints`, `pageJSON`): 38 MB of heap for the same version.
- Errors are `PenpotError`; their texts live in the app's resources, `ServerMessage`
  says what a server body means.
- Texts: the app's strings come from the iOS string catalog (34 languages, Penpot's own
  terminology); casing for buttons at the display layer, never in the strings.

## Build

```bash
export JAVA_HOME=/usr/local/Cellar/openjdk@21/21.0.10/libexec/openjdk.jdk/Contents/Home
./gradlew :core:test
```

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:installDebug
```

Gradle 9.9.3 (wrapper), Kotlin 2.4.21, AGP 9.5.3 (built-in Kotlin: no `kotlin-android`
plugin), Compose BOM 2026.11.01, minSdk 28, targetSdk 37, compileSdk 37.2 (Compose 1.13
needs Android 17's minor release 37.1 or later; AGP fetches the platform). Google Play
requires API 36 or later for new apps since 2026-08-31. Android Studio 2026.2 with the
SDK in `~/Library/Android/sdk` (`local.properties`, not committed).

Emulator: AVD `Medium_Phone_API_37.0` (arm64). The local Penpot devenv
(`http://localhost:3450`, demo login on) is reached with
`adb reverse tcp:3450 tcp:3450` and the "Dev :3450" preset (`localhost`, as on iOS). Not
via `10.0.2.2:3450`: on this Mac something else (a Caddy) answers there with an empty
body. Plain http to self-hosted servers is allowed by `network_security_config.xml`.

## Progress (port from iOS)

Done: `core` client, models, errors, auth API, accounts; design system, icons, strings,
launcher icon; login, registration, recovery, account switch; the dashboard (teams, team
overview, projects, files, libraries, recent files, templates); settings; the comments
inbox and threads; the file viewer (outline cache, the on-device renderer, board grid,
board detail with pins); the native prototype player (`ui/viewer/prototype`:
`PrototypeModel` in `core`, `PrototypeStage` for what plays, `PrototypeStageView` for the
gestures and the pagination, the board strip, comments mode, full screen); the native page
canvas (`ui/viewer/canvas`: boards and islands in Penpot's paint order on the page's canvas
color, each tile drawn at the resolution its size on screen needs, names, pins and the
other sessions' pointers in screen space: `PresenceCursors`, Penpot's pencil path in the
session's color with the name, gliding 0.12 s in canvas coordinates, gone 5 s after the last
`pointer-update` (`LiveFile.pointers`)). Texts' bullet lists (Penpot 2.21) are drawn as on
iOS (`PenpotSVG` `bullet`, an inline-block pulled out by a negative margin, because WebKit
placed positioned elements in a `foreignObject` wrongly). Comment pins everywhere come from `FileComments` and `MovableCommentPin`. Inspect
(`core/inspect`: `InspectCSS`, `InspectBoard`, `InspectMeasure`; `ui/viewer/inspect`): a tap
picks a shape, a touch and hold measures from it to the shape under the finger (Penpot's
hover), sliding on follows the finger, the last one stays until the selection changes. The
hold is its own one-finger gesture last in `ZoomableBoard`'s chain, so it sees the finger
first and consumes it; the zoomed board pans only past the touch slop (a still finger
trembles, which panned the board and ended the hold) and ignores consumed changes; a
measuring lift is consumed, so the tap doesn't take it. A hint names the gesture the first
three times a layer is picked (`AppSettings.measureHints`). Tabs as in Penpot since 2.12:
Layers, Styles (the default; `core/inspect/InspectStyles`, the iOS app's port of
`styles.cljs`: panels per shape type, "Token Sets & Themes", each value's applied design
token with what it resolves to, Penpot's shorthands; the same tests), Computed (the older
Info) and Code. Token themes can be switched in the token view for looking only
(`TokenThemeChoices`, `TokenLibrary.activating`); the Styles tab resolves tokens under them.
Under a text's panel, the app's own contrast check (`core/inspect/InspectContrast`, Penpot has
none): each text block's color against what lies behind the text's centre in the page data,
WCAG 2's ratio cut to two places, AA / AAA; an image behind can't be measured.
"Show guides" in the board detail's ⋮ menu (`AppSettings.showsGuides`, Penpot's
`:display-guides`): the layout grids of the board and the boards inside it and the page's
ruler guides (`core/inspect/LayoutGuides`, a port of `grid.cljc` / `frame_grid.cljs`; the
page's `guides` read by `PenpotSVG.Page`), drawn 1 dp wide over the board.
Wide screens (≥ 600 dp: a tablet, a foldable, landscape) give the board detail Penpot's
view-mode sidebars, as on iOS, decided by the width: left the page's boards (`BoardColumn`,
200 dp; a tap moves the pager) or, inspecting with room for both sidebars, the layers
(`InspectLayerList`, Penpot's `inspect/left_sidebar.cljs`); right the inspect panel (without
its Layers tab beside the layer sidebar, 360 dp with it) or the comments list
(`CommentListSidebar`, Penpot's "Show comments list", a checkable ⋮ entry replacing "Comments
in this file" there, `AppSettings.showsCommentsList`). Sidebars are Penpot's 318 px, at most
45 % of the width; the board keeps at least 360 dp. The panel's color space menu sits beside
its X, as on iOS, so four tabs fit a sidebar. The page canvas has the comments list on the right
too and, where the canvas keeps 640 dp beside it, Penpot's workspace sidebar on the left
(`canvas/PageSidebar`: the pages, then the page's root boards; a board is fitted into the view,
`CanvasViewState.fit`). The player shows the comments list beside the stage in comments mode
only, never in full screen. One setting for all three (`AppSettings.showsCommentsList`); the
widths are `ui/viewer/WideLayout`'s.
The dashboard, in a window at least 700 dp wide, has Penpot's dashboard sidebar beside the
`NavHost` (`dashboard/DashboardSidebar`, as on iOS: the inbox and files kept offline, the team
selector with the team's actions (`TeamActions`, shared with the teams screen), then the team's
search, recent files, projects, drafts, members, sources, recently deleted and pinned projects,
counts from `loadTeamOverview`). The NavHost's root (`TeamsRoute`) is then the section picked
(`WideDashboardSection`; the section screens take a null `onBack` there), a pick pops back to
it, and the pick is saved across rotation. Unlike iOS (whose sidebar the system's button
hides) the sidebar steps aside by itself while a file's screens are open (`FILE_ROUTES`), as
Penpot leaves its dashboard for a file. Lists and forms keep Penpot's widths on wide screens
(`penpotReadableWidth`, `readableListPadding` for lazy lists: 412 sign-in and the message of an empty or failed page, 500 settings, tabs and bottom bars, 712
lists, 1000 team tables), and a `PenpotSheet` opens as a window in the middle (at most 600 by
760 dp, a tap beside it closes it) where the window is at least 600 dp wide and high.
Below the panels, as in
Penpot's `attributes.cljs`: the component's annotation (`InspectLibraries`, from the kept
outlines: the file's own, a library's once opened or kept offline; outlines keep annotations
since `FileOutline.CURRENT_ASSETS_VERSION` 2, older ones are loaded anew once) and the
shape's exports (`PenpotExport.ShapeExport`, `exportShape`: one `export-shapes` job, a single
export carries its suffix in the name as Penpot's does, several come as a ZIP). The Code tab
is Penpot's `code.cljs`, as on iOS: "Copy all code", the CSS, the markup with the HTML / SVG
switch, sections folding and scrolling sideways, long code cut for display
(`InspectMarkup.preview`). `core/inspect/InspectMarkup` writes the HTML exactly as Penpot's
frontend does (tests hold its output) and formats the SVG of `PenpotSVG.Page.markup` (texts
as SVG `<text>` from `positionData`); code is made off the main thread (`produceState`).
"Copy all code" embeds images and fonts as data URIs (`PenpotClient.resource`, with the
session); a clip travels through a binder transaction, so a page over ~700 KB keeps its URLs,
and the copy is guarded. `InspectCSS` has upstream's gradient CSS (angles, ellipses,
`border-image`). Recent files are launcher shortcuts (`RecentFileShortcuts`, the iOS app's
Spotlight and Shortcuts): a dynamic shortcut `<account id>/<file id>` per file opened
(`pushDynamicShortcut` keeps the newest), opening `viewerforpenpot://open?url=` with
`EXTRA_ACCOUNT_ID`, so `AppState.open(link, accountID)` switches to that account; a file the
server says is gone leaves, forgetting or removing an account (`onForgetKnownFiles`) takes
its files. Icon: `ic_shortcut_file` (adaptive, Penpot's document glyph). The emulator also
carries the debug build (`….debug`): its icon shows no shortcuts of the github build. The file sheets (info,
versions, share links), members and invitations, fonts (read from the font's `name`/`OS/2`
tables in `FontFileMetadata`, chunked upload), Recently Deleted, the team search. The launch
screen is the iOS lockup (`Scripts/make-launch-logo.sh`; `drawable/splash_icon.xml` sizes it
for the system splash, which scales a 108 dp icon box to 192 dp).
Board export (exporter jobs, selection mode, share sheet via FileProvider), .penpot download
and import, the file's library and tokens (`FileAssetsScreen`), the file's search
(`FileSearchModel`; a hit opens Inspect on the shape).
Live changes (`PenpotNotifications` websocket, `LiveFile` owned by the file's model: changed
boards get their own render revision, pages swap in place, presence row, the others'
pointers). Tested against a second session simulated by a script (a demo account's cookie,
`subscribe-file`, `pointer-update`s).
Comments written without a connection wait (`data/CommentOutbox`, `core/model/PendingComment`;
Penpot's web app loses them): a new thread or a reply written offline, or failing for want
of a connection, is kept in `filesDir/CommentOutbox.json` and sent, the oldest first, at launch,
when the network comes back, when the app comes to the front and every 30 s while some wait
(`CommentOutboxSender` in `RootScreen`); a refusal keeps it with its reason. Gray dashed pins on
the board detail (send now or delete), replies under their thread, all of a file in "Comments in
this file"; forgetting an account deletes its. Tried on the emulator with
`adb shell svc wifi disable` / `svc data disable`. Boards in iOS search have no Android
counterpart.
Penpot links (`PenpotLink` in `core`, every format Penpot makes): `viewerforpenpot://open?url=`
and "Share → Viewer" are intent filters on `MainActivity` (`singleTask`, `onNewIntent`); the
dashboard's Open Link sheet; `AppState.open` picks the account (switching, or asks:
`unopenableLink`, `LinkDialogs` in `RootScreen`); `OpensPendingLink` in `DashboardFlow` pushes
team and file (`FileRoute.link`), whose model follows it (`FileViewerModel.followLink`: thread,
board, canvas, player at the view mode's board). A share link no signed-in account can read
plays in `SharedLinkScreen` over everything: `PenpotClient.sharedFile` (cookie-less, the
bundle's pages and fonts in `PenpotClient.shared`), no comments. Tested on the emulator with a
second address for the devenv (`127.0.0.1:3450`, which no account uses).
Penpot's own web app (`ui/viewer/web`; scripts, CSS and addresses in `core/web/PenpotWeb`):
the view mode over the player (its ⋮ menu, a share link's too, without the session) and the
live canvas (`LiveCanvasRoute`: the page canvas' and board detail's ⋮, an empty file's "Open
canvas"), the workspace view-only by `READ_ONLY_GUARD_JS`, touches as wheel events, the
WebGL switch in Appearance with a fallback when the renderer dies. Scripts run at document
start (`WebViewCompat.addDocumentStartJavaScript`) and report through the `PenpotAndroid`
JavaScript interface. **A web view must have a definite height** (`MATCH_PARENT`): wrapping
its content, `vh` (Penpot's `--page-height: 100dvh`) is 0 and the workspace is 0 px tall.
**It must be clipped** (`clipToBounds`): until a page has painted, it fills the whole window,
over the bar with "Done" and the page's name. The live canvas' error leads to the app's own
view first (`CanvasNativeView`: the board, or the page canvas at the live canvas' page), the
retry second. To see it, crash the renderer: `Page.crash` over the DevTools protocol.
Debug builds' web views can be inspected: `adb forward tcp:9222
localabstract:webview_devtools_remote_<pid>`, then the DevTools protocol on `localhost:9222`.
"Available Offline" (`ui/offline/OfflineFiles`, the copy in `core/offline/OfflineStore`, in
the app's files, not its caches): the outline, every page and what the screens draw (boards
as Preview and Detail, islands, the player's boards and fixed layers as Prototype, component
previews only: a design system's details would be hundreds of MB; asset pictures), named by
revision and render version. Readers fall back to it: `PenpotClient.pageJSON(revision)`, the
render cache (`BoardImageCache.image`), the file model's outline. `NetworkStatus` says when
there is no network; then nothing is drawn. Entry points: the file menu, the info sheet's
switch, Dashboard → Offline, and the dashboard itself when the server can't be reached.
Tested with airplane mode (the devenv stays reachable through `adb reverse`, which doesn't go
over the network: remove it to cut the server off). Plants-app keeps 278 drawings, 89 MB.
The external display (`ExternalDisplay.kt`): a `Presentation` on the first presentation
display while the player is open (and the ⋮ menu's switch is on) holds a second
`PrototypeStage`, the phone stage's `mirror`: `MirrorEvent`s (each board with its transition,
overlays opening and closing) with the phone's bitmaps, the scroll as a fraction, the zoom
and the laser pointer's board point; it never renders. The emulator gets a display with
`adb shell settings put global overlay_display_devices 1280x720/240` (`null` removes it).
Favorites (the iOS app's): files and boards kept at hand, per account, in the app's files
(`Favorites/<account id>.json`, `FavoritesStore` in `core`, tested there; `Favorites` in
`ui/dashboard` makes them observable). Added from a file's menu (`FileMenu`), a board's menu
in the grid and the board detail's ⋮, and File info's switch; listed under Dashboard →
Favorites and in the wide dashboard's sidebar, a board with its newest cached preview
(`BoardImageCache.newestPreview`), else Penpot's thumbnail, opening in its file through a link to it
(`Favorite.boardLink`, `NavController.openFavorite`). An opened file updates its favorites'
names and boards; forgetting or removing an account deletes them (`onForgetKnownFiles`).
Printing, the change log, the presenter view and "Play automatically" (the iOS app's, see its
notes):
- **Printing** (`BoardPrinting.kt`): a board's menu in the grid, the board detail's ⋮, the
  selection's printer button and Ctrl+P hand the detail renders (pictures; Android has no PDF writer
  for a web page's vectors) to `PrintManager`. Android puts a finished PDF's page in the
  paper's top left corner, so `BoardPrintAdapter` makes the pages at the paper size the dialog
  asks for (`PrintedPdfDocument`), each board fitted into the printable area and centred.
- **The change log**: `file-change` carries its `profile-id` (`Event.FileChange.profileID`);
  `LiveChanges.record` in `core` (tested) merges one person's changes to one page within five
  minutes; `LiveFile.changes`, `FileChangesRow` / `FileChangesSheet` in `FileChanges.kt`. To
  try it, change a file with `update-file` from a script while the app has it open.
- **The presenter view** (`PresenterPanel.kt`, `AppSettings.prototypePresenterView`) and
  **"Play automatically"** (`PrototypeStage.advance`, `PrototypeTransition.slideshow`; the
  screen stays on, `keepScreenOn`). The emulator gets a second display with
  `adb shell settings put global overlay_display_devices 1280x720/213` (a real
  `FLAG_PRESENTATION` display the mirror uses); `settings delete global
  overlay_display_devices` removes it.
- The wide dashboard's sidebar has the profile at its foot (`SidebarProfile`), as Penpot's.

Keyboard, mouse and dragging (the iOS app's, see its notes): `PenpotShortcut` in `core` holds
the shortcuts (Ctrl for ⌘) and matches a key press, first by its keys, then by what it types
(Shift and 0 is "Reset zoom" on a German keyboard too). `MainActivity.dispatchKeyEvent` hands
keys to `ShortcutDispatcher` before Compose, whose focus the arrows and Space would move; the
last screen with `KeyboardShortcuts(…)` in the composition has them, a focused text field
keeps all but Ctrl ones, sheets and menus are windows of their own. Esc is handled by the
screens (its fallback to Back doesn't always come). `onProvideKeyboardShortcuts` fills
Android's own list (Meta and "/"), Settings has ours. `Modifier.mouseWheel` pans and, with
Ctrl, zooms the views that move by their own gestures (board detail, page canvas, player);
hovering measures in Inspect. `Modifier.draggableBoard` drags a board out (touch and hold,
then move, also from under the card's menu; a mouse just pulls) as a PNG at 2x through
`ExportFileProvider`, which waits for a drawing still under way. Files (DocumentsUI) takes
nothing from other apps. To try it: `adb shell input keycombination`, `input keyevent 35 37`
(G I, in one call: two take longer than its second), `input mouse scroll x y --axis
VSCROLL,-3` (a scroll by 0 shows the pointer), `input draganddrop`.
`PenpotTheme` gives text without a color the foreground (it was black on a dark page outside
a scaffold), and `MainActivity` the system bars the app's appearance.
Release (2026-12-02): signed with the upload key from the git-ignored `keystore.properties`
(the key in `../signing/`), version 1.3.0 (code 1; 1.3.1 is code 2), R8 with resource shrinking, checked on the
emulator. The APK for GitHub releases is the `github` build type (`assembleGithub`: the
release build signed with the **app signing key** from `apk-signing.properties`), the key
Play App Signing gets too, so both install over each other (`PlayStore/README.md`). A
release APK is checked on the AVD `Release_Test` (no accounts of the user's), never by
replacing the build on `Medium_Phone_API_37.0`: another signature means uninstalling. No
app data goes into backups or device transfers (`data_extraction_rules.xml`). Store texts
and Console answers in `PlayStore/`; the privacy policy (iOS repo `docs/`) covers Android.
Open: the Play Console account's verification (since 2026-12-08), screenshots, the closed
test (12 testers, 14 days).
