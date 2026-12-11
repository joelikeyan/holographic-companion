# Build and device verification

Build host: Linux x86_64 with JDK 17, Gradle 8.13, Android Platform 36, and
Build Tools 36.0.0.

| Gate | Result | Evidence |
|---|---|---|
| Single-app build | Passed | The populated offline Gradle cache produced debug and signed release variants of the same application, com.cortana.hologram. The Companion Lab is a library inside the APK. |
| JVM tests | Passed | 17 passed, including dispatch-budget completion, app-name matching, room gestures, schema and policy checks, and same-package lab-window isolation. |
| Lint | Passed | Android lint completed with warnings and no errors. |
| APK package and signing | Passed | Package, API 30 minimum, API 36 target, ARM64 and x86_64 ABIs, Android signatures, and 16 KiB ZIP alignment verified. |
| Packaged features | Passed | APK inspection found the overlay, accessibility service, workspace, chat, and lab activities, and both local browser pages. No INTERNET permission or CCT transport discovery service was present. |
| SHA-256 | Passed | The two build variants match [SHA256SUMS](SHA256SUMS). |
| Physical device validation | Not run | The instrumented test APK built, including the unsaved lab draft resume regression. Cloud ADB found no connected Android device. Installation, permission onboarding, real phone control, speech, image OCR and model inference were not verified on hardware. |
| Model comparison | Not run | No compatible local weights or test device were available. |

The release certificate SHA-256 is
49a81f3dab5ff33567c816029fa0ae41689f9e29de7e79dcf45fe6732bb99ca9.

See [device evaluation](evaluation.md) and the [Windows source map](windows-source-map.md).
