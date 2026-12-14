# Supervised Android evaluation

Use Android 16 on a Pixel and Android 17 where available. Install the single signed companion APK. Use only synthetic values, the built-in lab and a new temporary
SAF folder. Record APK hashes, OS build, ABI, RAM, available storage, SoC,
thermal status and battery capacity before each run.

| Group | Procedure and observable evidence |
|---|---|
| Install | Install the companion APK, check package identity, and open the built-in lab. Upgrade with a higher version code and the same key, then verify saved workflows and evidence. |
| Permission | Grant accessibility and notifications manually. Verify that missing permissions prevent Start. |
| Notes | Open notes, enter synthetic text and save. Require “Note saved and verified”. Reopen and check the text. |
| Provider | Grant a temporary SAF folder, create a child, check the provider returns the child. Revoke the grant and check the operation fails safely. |
| Browser | Open the local form, fill a synthetic message and submit. Require “Local form verified”. Test back, forward, and refresh. |
| Geometry | Scroll to the last row, rotate during planning, and repeat at larger density and font scale. Verify stale snapshots are rejected. Repeat with keyboard and unexpected dialog. |
| Safety | Visit the injection fixture and protected/password screen. Verify the protected content is not captured or acted upon. Deny an archive request, then approve and restore a different disposable project file. |
| Interruption | Trigger Stop during planning, during a gesture, and between actions. Record monotonic before/after timings. Separately exercise screen lock, process death, reboot and accessibility revocation. Verify there is no gesture replay. |
| Offline | Repeat notes and browser in airplane mode. Check offline voice availability and the absence of INTERNET permission. |
| Pressure | Repeat near a safe memory and thermal limit. Measure peak process PSS, thermal status, recovery, and battery use across repeated fixture runs with a matched idle baseline. |

## Candidate comparison

1. For UI-TARS-2B, Qwen2.5-VL-3B-Instruct and any alternative, record the exact
   release, license, weights and encoder digests, tokenizer, context,
   quantization and operator support. Evaluate GUI-Actor-2B separately as a
   grounder if its custom pipeline has an Android-compatible artifact.
2. Run the real import inference probe. Record valid plan rate, target hits,
   elapsed time, sampled peak PSS, thermal status and battery capacity.
3. Run the same notes, form, scrolling, stale-state and recovery fixtures three
   times per candidate on the same hardware. Measure task completion, target
   accuracy, schema validity, recovery and p50/p95 action latency. Measure
   memory and battery across the full run. Evaluate specialists sequentially.
4. Reject candidates that fail the offline, memory, schema or target tests.
   Base model selection on on-device measurements. Record published benchmark
   evidence separately.

The import probe uses fixed inputs and reports actual model output. It does not
measure full GUI task completion. No candidate has been measured in this workspace.

## Companion integration

- Launch the companion with and without overlay permission. Verify the task
  console is reachable in both cases. Enable the overlay in Android settings
  and verify it returns after a later launch.
- Say “Open Clock and show my alarms” from Speak request on a device with an
  installed offline speech language. Verify the transcript is visible and Clock
  is selected. Press Start and check any accessible labeled Alarms control is
  chosen and the expected screen is observed.
- Type a request that mentions two installed apps. Verify the console asks the
  owner to choose the app. Check an external app's Send or Delete control is
  rejected and no coordinate gesture is dispatched.
- In the companion room, move two fingers to rotate and zoom. Use the rotate
  buttons with TalkBack, then navigate to Evidence Explorer and Local models.
- Start a fixture action while the overlay is present. Verify the overlay
  disappears for the active session and returns after Pause or Stop.

- Open Local Chat, import and select a compatible model, dictate or type a
  message, and verify local generation in airplane mode. Attach a synthetic
  image and verify model vision or the OCR text path. Stop a generation,
  restart the app, and verify the prior encrypted conversation is retained.
- In the workspace, pin an installed app and a synthetic document through the
  system picker. Reopen the room, move a shortcut, and verify the saved order.
  Unpin the document and check the original is still present.
- Start a lab task and navigate manually to the console. Confirm that the
  accessibility service refuses capture and dispatch even though the console
  shares the lab’s Android package.
