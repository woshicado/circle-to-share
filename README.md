# Circle to Share

> [!WARNING]
> **Built with AI/LLM assistance.**
>
> This app was written with assistance from Claude (Fable and Opus).
> Expect the kinds of mistakes LLMs typically make.
> Review the code before relying on it, and please report anything that looks off.

Grab the screen from anywhere, crop it, share it — without saving anything to your device.

<p>
  <a href="https://play.google.com/store/apps/details?id=eu.woshicado.circletoshare"><img src=".github/badges/get-it-on-google-play.svg" height="56" alt="Get it on Google Play" /></a>
  <a href="https://f-droid.org/packages/eu.woshicado.circletoshare/"><img src=".github/badges/get-it-on-fdroid.svg" height="56" alt="Get it on F-Droid" /></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22eu.woshicado.circletoshare%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fwoshicado%2Fcircle-to-share%22%2C%22author%22%3A%22woshicado%22%2C%22name%22%3A%22Circle%20to%20Share%22%7D"><img src=".github/badges/get-it-on-obtainium.png" height="56" alt="Get it on Obtainium" /></a>
</p>

Or grab the APK from the [latest release](https://github.com/woshicado/circle-to-share/releases/latest).

<table>
  <tr>
    <td align="center" valign="top" width="33%"><img src=".github/demo/circle.webp" width="240" alt="Circle to crop" /><br /><b>Circle to crop</b><br /><sub>Invoke the app, draw, and adjust.</sub></td>
    <td align="center" valign="top" width="33%"><img src=".github/demo/share.webp" width="240" alt="Share" /><br /><b>Share</b><br /><sub>Share without saving.</sub></td>
    <td align="center" valign="top" width="33%"><img src=".github/demo/copy_text.webp" width="240" alt="Copy text" /><br /><b>Copy text</b><br /><sub>Copy the selection's text.</i></sub></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="33%"><img src=".github/demo/qr.webp" width="240" alt="QR codes" /><br /><b>QR codes</b><br /><sub>Follow or copy on-screen QR codes.</sub></td>
    <td align="center" valign="top" width="33%"><img src=".github/demo/scrollshot.webp" width="240" alt="Scrollshot" /><br /><b>Scrollshot</b><br /><sub>Automatically scroll for long shots.</sub></td>
    <td align="center" valign="top" width="33%"><img src=".github/demo/sideways.webp" width="240" alt="Sideways scrollshot" /><br /><b>Sideways scrollshot</b><br /><sub>Auto-discovered sideway scrollshots.</sub></td>
  </tr>
</table>

Trigger it → the screen freezes → circle what you want → **Share**, **Copy** or **Save**.
A shared or copied crop lives only in the app's private cache (auto-cleaned after an hour);
only **Save** puts it in a folder of your choice (default: `Pictures/Screenshots`).

The loop's outline becomes a crop box you can resize and reposition. Prefer dragging a rectangle directly? Turn off **Circle to crop** in the app.

**Scrollshots**: switch on **Scrollshot support** in the app and the crop tool gains **More above** and **More below**. The step size and a (best-effort) removal of scrollbar handles can be set. Needs the accessibility service, which performs the scroll as an injected swipe.

**Copy text**: a button beside **Copy** puts the text of your selection in the clipboard.

## Triggering it

Use any of these (anything not assistant-powered will need the accessibility fallback):

- **Power button (press & hold)** — works via the digital-assistant role.
- **Swipe up from a bottom corner** — another way to invoke the digital assistant, if enabled in your system settings.
- **Quick Settings tile** — add it with the **Add Quick Settings tile** button in the app (Android 13+), or by hand: pull down the shade → edit (pencil) → drag the *Circle to Share* tile in. Tapping it collapses the shade and captures what was behind it.
- **Floating bubble** — an optional, always-on-screen draggable button (toggle in the app). Tap it to capture from any app; long-press to open the app.
- **App shortcut** — long-press the app icon → *Capture*, or pin it to the home screen.
- **Automation apps** (Tasker, MacroDroid, Key Mapper, …) — pick the *Capture the screen* shortcut, start an activity with the action `eu.woshicado.circletoshare.CAPTURE`, or send that action as a **broadcast** with package `eu.woshicado.circletoshare`. The broadcast starts no activity, so nothing switches apps first (useful on ROMs/launchers where launching the shortcut jumps to the Home screen before capture, such as Good Lock on One UI 9).
- _Or any other way that starts your digital assistant_

<table>
  <tr>
    <td align="center" valign="top" width="25%"><img src="app/src/main/res/raw/help_trigger_power.webp" width="180" alt="Power button (assistant)" /><br /><sub>Power button (assistant)</sub></td>
    <td align="center" valign="top" width="25%"><img src="app/src/main/res/raw/help_trigger_corner.webp" width="180" alt="Corner Swipe (assistant)" /><br /><sub>Corner Swipe (assistant)</sub></td>
    <td align="center" valign="top" width="25%"><img src="app/src/main/res/raw/help_trigger_tile.webp" width="180" alt="Quick Settings tile" /><br /><sub>Quick Settings tile</sub></td>
    <td align="center" valign="top" width="25%"><img src="app/src/main/res/raw/help_trigger_bubble.webp" width="180" alt="Floating button" /><br /><sub>Floating button</sub></td>
  </tr>
</table>

## How it works

- The app registers as a **digital assistant** (`VoiceInteractionService`). Whatever launches the assistant — a press-and-hold of the power button, or a swipe up from a bottom corner — now opens the crop overlay instead of the previous assistant.
- The system hands assistants a screenshot of the current screen (`onHandleScreenshot`). On devices/ROMs that don't provide it to third-party assistants, an **accessibility service** (`AccessibilityService.takeScreenshot`) captures instead.
- The **Quick Settings tile** (`TileService`) is a third entry point that needs neither the assistant role nor a permanently visible button. It drives the same accessibility capture as the bubble: on tap it dismisses the shade (`GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE`), waits out the collapse animation, then shoots.
- From Android 15 the tile hands SystemUI an activity to start on a tap (`Tile.setActivityLaunchForClick`), which closes the shade itself. The app shortcut and automation apps start a similar activity (`CaptureTriggerActivity`, exported, action `eu.woshicado.circletoshare.CAPTURE`) that does not send a close shade event first; `CaptureReceiver` (exported, same action) answers explicit broadcasts directly without starting an activity.
- Shared images go out through a `FileProvider` URI backed by `cacheDir`; requiring no storage permission, no gallery entry, no cleanup chores.
- **Save** adds the crop to `Pictures/Screenshots` through `MediaStore`, which needs no storage permission either. A different folder can be picked with Android's folder picker (Storage Access Framework, `ACTION_OPEN_DOCUMENT_TREE`). Save falls back to `Pictures/Screenshots` in case of failure.
- **Scrollshots**: "More above" / "More below" ask the accessibility service to scroll the app underneath by an injected drag (`dispatchGesture`), take another screenshot and join it onto the picture by comparing rows of the two frames. A list of installed apps for per-app settings is read on the device when opening the per-app settings page.
- **Snap to screen content** (optional, off by default): when enabled, crop edges snap to the buttons, cards, and images that were on screen, read from the accessibility node tree. Element *positions* are read once, at the moment of capture.
- **Copy text** (experimental): while enabled, at the moment of capture, the *text* of the app windows on screen is read from the accessibility node tree and kept in memory while the crop tool is open. Tapping **Copy text** additionally runs OCR (PaddleOCR; on-device) over the selection.

## Build & install

With [mise](https://mise.jdx.dev/) (pins JDK 17 automatically):

```sh
mise run build                    # debug APK
mise run deploy --build           # build debug, then install on a connected device (adb)
mise run deploy --build --release # build the signed release, then install it
mise run deploy                   # install the newest existing APK (debug or release)
```

Or directly with Gradle:

```sh
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

Or open the project in Android Studio and hit Run.

Two builds differ only in how tips are taken: the default **foss** build (GitHub Releases, F-Droid) links to Ko-fi and has no Google libraries; the **`play`** flavor (Google Play: `-Pplay` on Gradle, `mise run bundle`, or `--play` on `build`/`deploy`) uses Play Billing.

### Tests

```sh
./gradlew testDebugUnitTest                     # JVM: which QR payloads get an "Open" button, and as what
./gradlew connectedDebugAndroidTest             # on a device/emulator: the crop overlay's touch gestures, the setup screen's color field
./gradlew -Pplay connectedPlayDebugAndroidTest  # the same for the Play build, plus: its billing telemetry stays off
```

The instrumented run stops the app's process when it finishes, after which Android leaves the accessibility service unbound — switch it off and on again in Settings → Accessibility before using the app on that device. While it runs it also switches **Detect QR codes** off and changes the **Highlight color**, and puts your settings back at the end.

## Permissions

None. The GitHub / F-Droid APK declares **zero** permissions — no internet, storage, camera, mic, or location.
The Google Play build adds only `com.android.vending.BILLING` (no prompt), for the optional tips; it has no internet access either — the purchase is handled by the Play Store app.
Screen capture is granted implicitly by the assistant/accessibility bindings, and sharing goes through a `FileProvider`, so nothing extra is needed.

## Setup on the phone

_Requires Android 11 or newer._

1. Open the app and follow the three steps:
   1. **Set as assistant**: Settings → Apps → Default apps → Digital assistant app → *Circle to Share*. If a "Use screen data" toggle appears there, turn it on.
   2. **Enable the fallback** (recommended): tap **Open accessibility settings**, read the disclosure of what the service accesses and tap **Agree**, then under Accessibility → *Circle to Share* turn on the master **Use** toggle. Only needed if step 1 alone shows "Couldn't get a screenshot", or for the tile, the bubble and snapping.
   3. **Test** with the in-app button, then try the real gesture from any app.

> [!NOTE]
> **"Restricted setting" blocking the accessibility toggle?**
>
> Because the app is sideloaded (installed outside an app store), Android blocks it from enabling accessibility until you explicitly allow it.
> If the toggle is greyed out or you see *"Restricted setting"*, go to **Settings → Apps → Circle to Share → ⋮ (top-right menu) → Allow restricted settings**, then return to Accessibility and enable the **Use** toggle.
>
> Official instructions: <https://support.google.com/android/answer/12623953#allowrestrictedsettings>.

## Notes

- Apps that set `FLAG_SECURE` (banking, DRM video) can't be captured.
- Tapping outside the selection clears it; with no selection, **Share** and **Save** use the entire screen.
- "Copy" puts the image on the clipboard (paste into messengers via Gboard etc.).
- Shortcuts in the overlay: **double-tap inside** the box shares, **long-press inside** copies, **double-tap on empty space** (nothing selected) exits. The top hint becomes tappable when your previous crop fits the new capture — tap it to restore that exact box.
- The accessibility service does nothing until you have agreed to the in-app disclosure — switching it on in Settings alone is not enough. Updating from a version before 0.3.0 with the service already on, the app asks the next time you open it; **No thanks** switches the service off.
- After an update that changes the accessibility service's declared capabilities (e.g. adding snap-to-content), Android may switch the service off — just re-enable it in Settings → Accessibility.

## Support

[![Support me on Ko-fi](https://img.shields.io/badge/Ko--fi-Support%20me-FF5E5B?logo=ko-fi&logoColor=white)](https://ko-fi.com/woshicado)

If this app is useful to you, consider supporting its development: ☕ **[ko-fi.com/woshicado](https://ko-fi.com/woshicado)**

## License

Circle to Share is free software: you can redistribute it and/or modify it
under the terms of the GNU General Public License as published by the Free
Software Foundation, either version 3 of the License, or (at your option)
any later version. See [LICENSE](LICENSE).

Built with open-source components under their own licenses;
see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

<sub>Google Play and the Google Play logo are trademarks of Google LLC.</sub>
