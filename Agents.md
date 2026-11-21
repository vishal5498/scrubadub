# Scrubadub (Android photo cleaner)

Personal app: swipe through photos to keep, delete, favorite, or send to a waiting room.
Package: com.example.scrubadub. Test device: Pixel 6a.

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

## Current goal
MVP: permission prompt, MediaStore paging, swipe card (4 gestures),
in-memory delete queue with undo, Apply delete button, Room for decisions.
Full spec: docs/requirements.md