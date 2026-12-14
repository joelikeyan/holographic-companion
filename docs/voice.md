# Zoey’s voice

Open **Settings → Zoey’s voice** in the task console. Tap **Heart** (default), **Bella** or **Sarah** to hear the same line and save that choice for the hologram, task status and Local Chat. All three are US English voices. The first line can take longer while the model loads. Tap the hologram during a prompt to cancel. A canceled prompt does not open the microphone.

Speech synthesis runs on the phone. The app keeps the existing on-device speech recognizer and has no Internet permission. Chat replies and status messages stay on the phone. Model loading and synthesis run off the UI thread. Long replies are split into short phrases. The phone’s media volume controls playback.

## Building

Run `python3 scripts/prepare-voice.py` from the repository root before Gradle. On Windows use `py -3 scripts/prepare-voice.py`. This downloads and verifies the pinned speech engine and voice archive, then prepares ignored files under `voice-pack/`. The archive and the AAR together are about 171 MiB. The prepared files can be reused offline.

Build the regular app with `./gradlew :app:assembleDebug :agent-core:test`. For a separate test installation use `./gradlew -PzoeyPreview=true :app:assembleDebug`. This second package is labeled **Zoey Voice Preview** and keeps its own settings and app data. A preview installation does not change the original. Verify the preview with the following command.

```sh
EXPECTED_APP_ID=com.cortana.hologram.zoeypreview bash scripts/verify-apks.sh app/build/outputs/apk/debug/app-debug.apk
```

For a permanent update, build the regular app using the same certificate that signed the installed version. Keep the existing installation if Android reports a signature mismatch.

## Voice sources

- [Kokoro-82M v1.0](https://huggingface.co/hexgrad/Kokoro-82M) from the [sherpa-onnx model release](https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models), Apache 2.0. The APK includes the model license at `assets/zoey/LICENSE`. The selected voices are af_heart, af_bella and af_sarah.
- [sherpa-onnx 1.12.30](https://github.com/k2-fsa/sherpa-onnx/tree/v1.12.30), Apache 2.0, with [ONNX Runtime](https://github.com/microsoft/onnxruntime) and [eSpeak NG](https://github.com/espeak-ng/espeak-ng) phoneme data. See the upstream projects for notices and source.
