# Windows-to-Android source map

All supported handset features ship in the com.cortana.hologram APK. Gradle
modules are source boundaries within that package.

| Desktop source area | Android equivalent and location |
|---|---|
| BumpTop camera and multi-touch gesture calculations | Kotlin orbit and bounded two-finger zoom in `agent-core` RoomCamera and the Canvas-based CompanionRoomActivity. |
| Windows desktop icon positions, shortcuts, and Explorer launch | App-private saved ordering, Android launcher intents, and URI-based document shortcuts in WorkspaceActivity. The room is an in-app desktop space. Android controls the system launcher’s icon placement and desktop state. |
| Windows DirectoryChanges, drive letters, and unrestricted file access | Android Storage Access Framework document grants and ContentResolver. ProjectFiles handles authorized folder creation and app-private archive/restore. Android limits access to files approved through its picker. |
| DirectX, Qt Windows views, desktop scene and settings | Android Canvas, Material 3 Compose, Android window insets, touch events, and DataStore settings. The desktop physics engine and arbitrary Explorer integration are outside this port. |
| Windows installer, UAC scripts, shell extensions, and release batches | Android package installer, manual platform permission screens, Gradle APK generation, and private sideloading. UAC elevation and system-wide shell extension hooks have no ordinary Android app equivalent. |
| Desktop voice CLI | Native on-device Android SpeechRecognizer, installed offline TTS, and a spoken draft in the console. |
| Bytebot desktop control and Vision-Agents screen perception | Package-scoped AccessibilityService control, verified window snapshots, bundled OCR, and image input to an imported model. The built-in Companion Lab supplies a private notes and WebView surface for coordinate-tested actions. |
| Ai Python/Ollama server, browser chat, and image upload | LocalChatActivity invokes LiteRT-LM directly and accepts user-picked images. It routes to model vision or bundled OCR, keeps encrypted recent turns, and reads replies with an installed offline voice. |
| MyAi mobile command center | Compose task, model, settings, and evidence screens backed by local Android storage. |
| Claude Code source snapshot and full desktop terminal bridge | The handset implements its own structured action contract, owner confirmation, and local audit. The reported proprietary snapshot, remote PTY, and shell bridge are outside the Android implementation. |

The Windows checkout also contains vendor SDKs, third-party build solutions,
installer assets and Windows service code. Those artifacts remain desktop
sources. The handset app uses the Android components above and needs no
Windows executable, VM, hosted model key, or extra helper APK.
