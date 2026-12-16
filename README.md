# Dengar

A simple Android music player. Paste a YouTube video or playlist link and Dengar
saves the audio on your phone as a small compressed file, so you can listen offline.
For personal use only.

## Features

- **Paste a link, get the song.** A playlist link downloads every song in it.
- **Share from YouTube.** In the YouTube app tap Share, then Dengar.
- **Small files.** Dengar picks YouTube's smallest Opus audio stream (about 50 to 70 kbps),
  so a 4 minute song is around 1.5 to 2 MB. No re-encoding, so no extra quality loss.
- **Lyrics.** Time-synced lyrics from [LRCLIB](https://lrclib.net). Turn on *Follow music*
  to auto-scroll with the current line highlighted, or turn it off and scroll yourself.
  Tap a line to jump there. Falls back to plain lyrics, or says when none are found.
- **High quality option.** Tick *High quality* to save YouTube's best audio-only stream
  (usually Opus 128 to 160 kbps, about 4 to 5 MB a song) instead of the small one.
  Its karaoke copy is high quality too. Adding a small song again with the box ticked
  replaces it, and remakes its karaoke copy if it had one.
- **Karaoke (minus one), with AI.** Tap *Make AI karaoke* on a song (or select several and
  tap the mic). Tap ⋮ on a song to make or delete its karaoke version. Nothing is made
  automatically. Dengar runs Deezer's open-source
  [Spleeter](https://github.com/deezer/spleeter) 2-stem model (MIT licence) on the phone, using the
  ONNX export from [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache 2.0) and
  ONNX Runtime. The model (about 35 MB) downloads once and is checked with SHA-256.
  The instrumental is saved as Opus at 64 kbps, or 160 kbps for high quality songs
  (AAC 96 or 256 kbps on Android 9 and older).
  Songs without an AI version use a quick live vocal cut instead.
- **Select and delete.** Long-press songs or playlists to select several, then delete.
- **Background play** with lock-screen and notification controls.

## Build

Every push to `main` builds a signed APK with GitHub Actions and publishes it on the
[`latest` release](../../releases/tag/latest).

Local build: `./gradlew assembleRelease` (needs JDK 17 and the Android SDK).

## Tech

Kotlin, Jetpack Compose (Material 3), Media3 ExoPlayer, NewPipeExtractor for YouTube,
OkHttp, Coil. Songs are stored in the app's own Music folder on the phone
(`Android/data/com.zul3.dengar/files/Music`); uninstalling the app removes them.
