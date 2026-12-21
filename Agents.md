# Scrubadub (Android photo cleaner)

Personal app: swipe through photos to keep, delete, favorite, or send to a waiting room.
Package: com.example.scrubadub. Test device: Samsung Galaxy S25 (SM-S931B), Android 17 / API 37.

## Stack
Kotlin, Jetpack Compose, minSdk 30, Room (KSP), Coil 3, Paging 3,
Telephoto, Media3 ExoPlayer. Versions live in gradle/libs.versions.toml.

## Rules
- Only edit the files I name. Ask before creating new files or adding dependencies.
- Do not change versions in libs.versions.toml.
- Keep android.disallowKotlinSourceSets=false in gradle.properties (KSP + AGP 9 workaround).
- No localStorage-style shortcuts; use Room for persistence.
- Deletes go to trash via MediaStore.createTrashRequest, never permanent unless asked.
- Give complete files, not fragments.

## Design
Requirements: "Photo Cleaner (Android): Product Requirements Document" (Claude doc). Screens: "Scrubadub: app screens" design (Game Boy Color and Arcade Night themes).
Both themes ship and are switchable (Home header); palettes in ui/theme, shared retro components in ui/RetroComponents.kt, font res/font/press_start_2p.ttf. Build new screens from those, never hard-coded colors.

## Current goal
Decisions persist in Room (ScrubadubDatabase v3: one row per swipe, undo = delete newest row; appliedAt marks rows applied to MediaStore, which can no longer be undone; settings table holds theme, session start, Space cleared / deleted counters).
Navigation is a small back stack in MainActivity: Home -> Review -> Summary, Waiting room, Delete, Favorites.
Done (commit 175c676): Home, Review in the design layout, Done applies queued favorites (createFavoriteRequest) then opens the session summary, waiting room (multi-select delete, swipe mode without swipe down), read-only Favorites, restyled Delete (Pending: Apply / Unqueue; Trash: Restore).
Tested on the API 37 emulator only. Next: test on the Galaxy S25 (migrations 1->2 and 2->3 with existing rows, trash + restore, favorite flag at Done, waiting-room delete, how Samsung Gallery shows them).
Start cleaning by album / month is in (Home -> Start cleaning -> Review limited to the selection; counts come from a MediaStore index in ReviewViewModel).
Not built yet: inspect mode (photo zoom, video), permanent delete and empty trash, Kept grid.