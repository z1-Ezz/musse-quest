# Musse Quest

An experimental open-source Horizon OS panel app for Meta Quest 3 / 3S that
brings a personal AI assistant into the headset as a floating, transparent
presence instead of a big window.

Created and maintained by **Z** ([@z1-Ezz](https://github.com/z1-Ezz)).

> Status: experimental personal project, actively developed. Expect rough
> edges; issues and pull requests are welcome.

## What it does

- Loads the assistant's official web app inside a transparent 2D panel on
  Horizon OS, so it is the real assistant with the same account and memory —
  not a disconnected avatar.
- Minimal on-screen UI: floating avatar, small speech bubble for subtitles,
  and a few Horizon OS-style buttons (captions, camera, microphone, hang up).
- Offline wake word ("Ei, Musse") using [Vosk](https://alphacephei.com/vosk/)
  to start/stop the voice call, with dictation kept as a separate control.
- "What am I seeing?" camera mode using the Horizon OS Passthrough Camera
  API (Quest 3/3S, Horizon OS v74+), with a MediaProjection fallback. The
  avatar hides, a reticle marks the capture area without resizing the panel,
  and a short clip (or key frames) is sent with the spoken question.
- Animated avatar layer with soft alpha, breathing/talking motion driven by
  microphone level, and a pseudo-3D mode.

## Build

No Gradle required. The build script downloads a minimal toolchain
(JDK 17, Android platform 34, build-tools 34) plus Vosk/JNA dependencies,
compiles with `aapt2` + `javac` + `d8`, and signs the APK:

```bash
./build.sh
```

The signing key is generated locally on first build under `signing/` and is
never committed (see `.gitignore`). Keep it safe: you need the same key to
install updates over an existing install.

Notes for building from this repository:

- `res/drawable/avatar_idle_sheet.xml` is a placeholder. Drop in your own
  `avatar_idle_sheet.webp` sprite sheet (8 columns, 384 px frames) to get
  the animated avatar; without it the app still runs and simply skips the
  avatar bitmap.
- Sideload the resulting APK with `adb install -r` or your preferred tool.
- Camera features need the headset camera permission; see
  [docs/README-ES.md](docs/README-ES.md) for the full Spanish documentation,
  permission commands and design notes.

## Privacy

The app talks to the assistant's official web origin only. Camera clips are
captured only when the user explicitly asks ("what am I seeing?") or taps
the camera button, and are sent to the user's own assistant session. No
analytics, no third-party trackers.

## License

[MIT](LICENSE) © 2026 Z.

Third-party components keep their own licenses: Vosk and JNA are Apache-2.0
and are downloaded at build time, not vendored in this repository.
