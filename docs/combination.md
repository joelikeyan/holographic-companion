# Combined Holographic Companion

The main application package remains **com.cortana.hologram**. It targets Android
16 (API 36) and requires API 30 or newer. The original hologram renderer and
foreground overlay service remain in the application. The launcher opens the
native task console and restores the overlay if its permission is already
granted. The console's overlay button opens the Android permission flow when
needed. The companion room can open the task console, Evidence Explorer and
local model manager. The workspace pins installed apps and documents selected through Android’s document picker.

## What the source projects contain

| Project | Source inspected | Integration |
|---|---|---|
| holographic-companion | Android launcher, floating avatar, foreground overlay and Android speech code. | Retained as the host. Speech uses the on-device recognizer and the bundled [Zoey voice](voice.md). Ordinary speech drafts a natural-language objective for owner review. |
| chatgpt-voice-assistant | Desktop Python CLI using PortAudio, OpenAI chat, and remote speech services. | Its voice workflow is represented through Android's offline APIs. No Python CLI or hosted clients were imported. |
| Vision-Agents | Python framework for real-time video agents with Stream transport and optional hosted inference plugins. | The local vision path uses Android accessibility windows, fixture screenshots, bundled OCR and the imported LiteRT-LM JNI adapter. The Python server and video transports are excluded. |
| Bytebot | The selected checkout contains Kubernetes Helm deployment charts, including an agent configured with a hosted model key. | The handset action loop comes from the existing OfflineAndroidAgent code. It applies the strict versioned contract, verifies results and exposes notification Stop. Helm and desktop automation are excluded. |
| BumpTop | Legacy Mac/Windows desktop with Xcode, Qt, DirectX and bundled platform dependencies. | The two-finger rotation and zoom calculations from BT_RotateDesktopGesture.cpp and BT_CameraZoomGesture.cpp were adapted to Kotlin. The Android room renders the gesture state and exposes console shortcuts. Desktop engines and assets stayed outside the APK. |
| my-ai-mobile-app | Expo/React Native command-center design plus an optional TypeScript backend with authentication and storage. | Native Compose provides the console and the progress, evidence and settings views. The Expo runtime, auth and cloud backend are excluded. |
| Ai | Desktop Python/Ollama multimodal chat and a browser front end. | Local Chat uses the imported on-device model, Android speech and read-aloud, image selection, image input or bundled OCR, and encrypted conversation history. |
| code-source-code-full | A TypeScript mirror that identifies itself as a reportedly exposed Claude Code source snapshot. | No snapshot code was incorporated. |

The Android agent is built from `agent`, `agent-core` and `runtime/native`.
The `fixtures` module is an Android library packaged in the same application.
The release APK includes the overlay, room, workspace, local chat, model
manager, task console, evidence, and the built-in Companion Lab for notes and
local browser tasks. There is one launcher application and no fixture APK to
install.

## GitHub build and install

Open the repository’s **Actions** tab and choose a successful **Build APK**
run. Download the **holographic-companion-debug-apk** artifact, extract the
ZIP, and open `app-debug.apk` on Android. The artifact includes a SHA-256
checksum. GitHub sign-in may be required to download the artifact.

The CI APK carries the runner’s debug certificate. Use a matching certificate
for upgrades, or use a separately signed release build for a stable update
path. A phone connection is only needed for the optional connected tests.

## Local build and install

Set JAVA_HOME to JDK 17, and set ANDROID_HOME to an Android SDK with the
command-line tools, Platform 36, Build Tools 36.0.0 and Platform Tools.

    python3 scripts/prepare-voice.py
    ./gradlew lint test assembleDebug :app:assembleDebugAndroidTest
    ./gradlew :app:connectedDebugAndroidTest

On Windows, use:

    py -3 scripts/prepare-voice.py
    .\gradlew.bat lint test assembleDebug
    .\gradlew.bat connectedDebugAndroidTest

A first build may provision dependencies. With the Gradle cache warm, add
`--offline` to the build command. Keep the same Gradle user home and SDK.

To sign a release, point OFFLINE_AGENT_KEYSTORE and
OFFLINE_AGENT_SIGNING_PASSWORD_FILE at protected files outside the project.
The signing alias is `offline-agent`. Build the single APK with
`./gradlew :app:assembleRelease`. The resulting
release certificate must match the installed APK for a data-preserving
upgrade. The main application ID retaining its existing value does not make
a differently signed APK upgrade-compatible.

For supervised ADB development use `scripts/deploy_holographic_companion.sh
DEVICE_SERIAL`. For sideloading, install only `app/build/outputs/apk/release/app-release.apk`.
Open the companion and use Android Settings to grant permissions. Select a
compatible local .litertlm artifact in Models. The model manager runs an import
probe before selection. Use the built-in Companion Lab for offline notes,
browser forms, and supervised tests.

## Scope and open work

See [supervised device checks](evaluation.md) and [build verification](verification.md).

- Type or speak a request such as “Open Clock and show my alarms.” The
  console matches installed app names or offers an app picker, then shows the
  selected app before the owner presses Start. Each session controls a single
  app. Cellular and other application networking are controlled by Android
  and the target app.
- External apps support accessible labeled controls, ordinary text entry,
  scrolling and Back in the selected app. Coordinate gestures and screenshots
  are scoped to the focused, identified Companion Lab window. Consequential or ambiguous controls
  require manual handling. The overlay is hidden during a run.
- The APK includes speech weights. Chat and vision model weights are separate. UI-TARS-2B-SFT,
  Qwen2.5-VL-3B-Instruct and GUI-Actor-2B still need compatible licensed
  artifacts and Android-device benchmarking. No checkpoint or runtime
  combination has been selected from real-device results.
- Speech input is offered through Android's on-device recognizer when present
  on API 31+. The typed console is available when recognition or an offline
  TTS voice is unavailable.
- The original hologram can run independently of task sessions. After a
  process restart, task checkpoints require a new explicit resume. Previous
  approvals do not automatically authorize a new dispatch.

The [BumpTop license](BUMPTOP-LICENSE.txt) applies to the camera calculation
adaptation in agent-core/src/main/kotlin/com/cortana/hologram/room/RoomCamera.kt.
See the [Windows-to-Android source map](windows-source-map.md) for module and
platform boundaries.
