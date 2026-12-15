# Yamada

[Русский](README.ru.md)

LSPosed module for the ColorOS Control Centre and lock screen.

[Download APK](https://github.com/immorgue/immo.yamada/releases/latest)

## Features

- Move and resize Control Centre tiles using the pencil menu.
- Add photo, collage, text, calendar, app shortcut, and external widgets to the lock screen.
- Export a bug report or a separate archive of system APKs from Yamada settings.

## Setup

1. Install Yamada on a rooted ColorOS device with LSPosed that supports libxposed API 102.
2. In LSPosed, enable Yamada for **System UI** (`com.android.systemui`) and **Wallpapers & style** (`com.oplus.wallpapers`).
3. Restart the affected processes or reboot. Open Yamada and enable **Resizable tiles** or configure your lock-screen widgets.

Compatibility depends on the firmware build.

## External widgets

The **External** widget lets any installed app drive a lock-screen card with its own data. It is available in two sizes:

| Widget | Size |
| --- | --- |
| **External** | 2×1 |
| **External compact** | 1×1 |

1. Add **External** or **External compact** in Yamada → Lock screen widgets.
2. Open the widget's editor and pick the **source app** allowed to update it; tapping the widget will open that app. Leave **Any app** to accept updates from every app.
3. Send an explicit broadcast from your app:

```kotlin
val intent = Intent("immo.yamada.action.UPDATE_WIDGET")
    .setComponent(ComponentName("immo.yamada", "immo.yamada.WidgetUpdateReceiver"))
    .putExtra("text", "❤ 123 days")           // legacy fallback for both sizes
    .putExtra("icon", base64Png)              // optional legacy icon
    .putExtra("text_1x1", "❤ 123")            // 1×1 External compact text (optional)
    .putExtra("icon_1x1", compactBase64Png)   // 1×1 image (optional)
    .putExtra("text_2x1", "❤ 123 days")       // 2×1 External text (optional)
    .putExtra("icon_2x1", wideBase64Png)      // 2×1 image (optional)
    .putExtra("source", context.packageName)  // fallback for Android 13 and older apps
    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)

if (Build.VERSION.SDK_INT >= 34) {
    // Android 14+ hides the sender unless the app opts in. This is the
    // trustworthy path; Yamada prefers this over the "source" extra.
    context.sendBroadcast(intent, null,
        BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle())
} else {
    context.sendBroadcast(intent)
}
```

A single broadcast can carry two render contexts: `text_1x1` / `icon_1x1` update the 1×1 **External compact** widget and `text_2x1` / `icon_2x1` update the 2×1 **External** widget. A size context is used when either of its extras is present; otherwise the widget falls back to the generic `text` / `icon`, so older senders keep working. Every external widget keeps its own content. The sender is identified by the Android package that sent the broadcast, so a widget bound to an app only accepts that app's updates — add several external widgets (both sizes, in any combination) and bind each one to a different app to show several apps' data at the same time. Since Android 14, `getSentFromPackage()` only works when the sending app enables `setShareIdentityEnabled(true)`; Yamada falls back to the `source` extra for apps that do not. The extra is routing, not authentication (it can be spoofed), while the OS-verified identity cannot. **Any app** keeps the open behavior where every sender updates the widget; the widget does not open an app when tapped until a source app is selected. The icon is a base64 PNG whose encoded length must stay under ~230 KB (the same limit Yamada uses for photos); square images suit the 1×1 card, wide images suit the 2×1 card. Settings are mirrored to System UI through LSPosed, so no root-only file access is needed.

Sample senders live in separate repositories so each can be built and shipped independently:

- [Love Days](https://github.com/Dim1xs/yamada-love-days) — draws a heart and a day counter, switches between the 1×1 and 2×1 layouts, sends the card at midnight, and reschedules after boot.
- [Sample Widget](https://github.com/Dim1xs/yamada-sample-widget) — minimal sender that only pushes the white text `Sample` in 1×1 and 2×1 modes.

## Build

Use JDK 17 or newer and Android SDK Platform 37 with build-tools 36.0.0.

```sh
./gradlew :app:assembleDebug
```

On Windows, double-click `build-app.bat` or `build-all.bat`. They discover a JDK and a writable Android SDK automatically; if the only SDK is under `Program Files`, `setup-sdk.bat` copies it to `%LOCALAPPDATA%\Android\Sdk`. Pass `--clean` for a clean build.

The APK is written to `app/build/outputs/apk/debug/`.

[`.github/workflows/build.yml`](.github/workflows/build.yml) builds the APK on every push to `test` or `main` and uploads it as the `yamada-debug` artifact, also linked from the run summary.

## Translations

Copy [the English strings](app/src/main/res/values/strings.xml) to `app/src/main/res/values-<language>/strings.xml`. Keep resource names, format placeholders such as `%1$d`, and the Android XML escaping. Omit entries marked `translatable="false"` and include the plural forms required by your language. Add the BCP 47 tag to [locales_config.xml](app/src/main/res/xml/locales_config.xml) and open a PR. For regional variants, use Android’s BCP 47 directory format, for example `values-b+pt+BR`. The app picker reads the same locale list as Android’s app-language settings.

## Bugs

Include your device model, firmware build, Yamada version, and steps to reproduce. Attach the bug report from Yamada settings if available. [GitHub Issues](https://github.com/immorgue/immo.yamada/issues)
