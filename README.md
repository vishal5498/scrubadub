# Scrubadub

A retro-styled Android app for cleaning up your photo library. Swipe through your photos and videos one at a time to keep, delete, favorite, or set aside for later.

<p align="center">
  <img src="docs/screenshots/home.png" width="24%" alt="Home screen: space cleared, and boxes for favorites, kept, delete and waiting room">
  <img src="docs/screenshots/review-keep.png" width="24%" alt="Review screen with a photo being swiped right to keep it">
  <img src="docs/screenshots/review-delete-arcade.png" width="24%" alt="Review screen in the Arcade Night theme with a photo being swiped left to delete it">
  <img src="docs/screenshots/home-arcade.png" width="24%" alt="Home screen in the Arcade Night theme">
</p>

## How it works

| Swipe | Decision | What happens |
| --- | --- | --- |
| → Right | **Keep** | Stays in your library and is marked as reviewed |
| ← Left | **Delete** | Queued; nothing is removed until you tap Apply |
| ↑ Up | **Favorite** | Marked as a favorite in Android when you tap Done |
| ↓ Down | **Waiting room** | Held so you can decide later |

Applied deletes go to the Android bin, not straight to permanent deletion. You can restore them from the Delete screen until Android clears them, after about 30 days.

## Features

- **Clean by album or month**, with a count of what is left in each
- **Progress is saved**, so you can stop and pick up where you left off
- **Undo** swipes that haven't been applied yet
- **Inspect** a photo with pinch or double-tap zoom, or play a video
- **Sort** by newest or oldest, and **share** straight from the review screen
- **Session summary** showing how many items you kept, queued, favorited and set aside
- **Space cleared** counter on the home screen
- **Two themes**, Game Boy Color and Arcade Night, switchable from the home screen

## Screenshots

| Start cleaning | Inspect | Session summary |
| :---: | :---: | :---: |
| <img src="docs/screenshots/start-cleaning.png" width="240" alt="List of albums with the number of items left to review"> | <img src="docs/screenshots/inspect.png" width="240" alt="A photo opened full size with its dimensions, date and file size"> | <img src="docs/screenshots/summary.png" width="240" alt="Summary of a session with counts and sizes per decision"> |

| Waiting room | Delete |
| :---: | :---: |
| <img src="docs/screenshots/waiting-room.png" width="240" alt="Grid of photos in the waiting room"> | <img src="docs/screenshots/delete.png" width="240" alt="Photos queued for deletion, with an Apply delete button"> |

## Install on your phone

You need an Android phone running Android 11 or later. Scrubadub isn't on the Play Store, so you install it from a file:

1. On your phone, open the [latest release](https://github.com/vishal5498/scrubadub/releases/latest) and download the `.apk` file under **Assets**.
2. Open the downloaded file from your browser's downloads or the Files app.
3. If Android says it can't install unknown apps from this source, tap **Settings**, turn on **Allow from this source**, and go back.
4. Tap **Install**. If Play Protect shows a warning because it doesn't recognize the app, open the details to find the option to install anyway.
5. Open Scrubadub and allow access to your photos and videos.

**On a Samsung phone:** if the install is blocked, turn off **Settings → Security and privacy → Auto Blocker**, install the app, then turn it back on.

**To update:** download the newer `.apk` and install it over the old one. Your progress is kept.

**First time using it?** Tap **Start cleaning**, pick an album or month, and start swiping. Deletes only happen when you tap **Apply**, and they go to the bin first, so you can restore them.

## Built with

- Kotlin and Jetpack Compose
- Room for decisions and settings
- MediaStore for the library, bin and favorites
- Paging 3 and Coil 3 for loading photos
- Telephoto for zoom, Media3 ExoPlayer for video

## Build from source

You need Android Studio with the Android 37 SDK, and a device or emulator running Android 11 (API 30) or later.

1. Clone the repository and open it in Android Studio.
2. Let Gradle sync, then run the `app` configuration.

Or from the command line, with a device connected:

```sh
./gradlew installDebug
```

The app asks for access to your photos and videos on first launch. If you allow only selected photos, it works with just those.

## Credits

The pixel font is [Press Start 2P](https://fonts.google.com/specimen/Press+Start+2P). Photos in the screenshots are from [Unsplash](https://unsplash.com), via [Lorem Picsum](https://picsum.photos).
