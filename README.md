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
- **Karaoke (minus one).** A live vocal remover cancels the centre-panned lead vocal
  while keeping bass and drums. Works offline with no extra storage. Some songs keep a faint voice.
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
