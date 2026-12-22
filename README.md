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
- **Karaoke (minus one), made online.** Tap ⋮ on a song, then *Make karaoke version*
  (or select several and tap the mic). Nothing is made automatically, and no AI model is
  downloaded to the phone. Dengar sends the song to your own free Hugging Face Space,
  which removes the singer with [Demucs](https://github.com/adefossez/demucs) (MIT licence)
  and sends back the instrumental as Opus (64 kbps, or 160 kbps for high quality songs).
  Songs without a karaoke version use a quick live vocal cut instead.

  **Setting up the Space (once):**
  1. Make a free account at [huggingface.co](https://huggingface.co).
  2. Create a new Space: SDK *Gradio*, hardware *ZeroGPU*.
  3. Upload the three files in [`karaoke-space/`](karaoke-space): `app.py`,
     `requirements.txt`, `packages.txt`. Leave the Space's own README as it is.
  4. Make a *Read* token at huggingface.co/settings/tokens.
  5. In Dengar, tap ⋮ > *Karaoke server* and enter the Space name (like
     `yourname/dengar-karaoke`) and the token.

  Free accounts get 5 minutes of ZeroGPU time a day. A sleeping Space takes a few
  minutes to wake up for the first song.
- **Select and delete.** Long-press songs or playlists to select several, then delete.
- **Background play** with lock-screen and notification controls.
- **Check for update.** Tap ⋮ > *Check for update*. If the
  [`latest` release](../../releases/tag/latest) has a newer version, tap *Update*:
  Dengar downloads the APK and opens Android's installer. The first time, allow Dengar
  to install apps when Android asks.

## Build

Every push to `main` builds a signed APK with GitHub Actions and publishes it on the
[`latest` release](../../releases/tag/latest).

The signing key is not in the repo. Actions reads it from four repository secrets:
`DENGAR_KEYSTORE_B64` (the .jks file as base64), `DENGAR_KEYSTORE_PASSWORD`,
`DENGAR_KEY_ALIAS` and `DENGAR_KEY_PASSWORD`. The build stops if they are missing.

Local build: `./gradlew assembleRelease` (needs JDK 17 and the Android SDK).

## Tech

Kotlin, Jetpack Compose (Material 3), Media3 ExoPlayer, NewPipeExtractor for YouTube,
OkHttp, Coil. Songs are stored in the app's own Music folder on the phone
(`Android/data/com.zul3.dengar/files/Music`); uninstalling the app removes them.
