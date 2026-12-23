# Chapter Reader

An Android chapter reader that can fetch a public HTTPS chapter page, save it in the app for offline reading, and export a standalone HTML copy to a location selected on the device.

## Features

- Open a chapter from an HTTP/HTTPS URL or an HTML/text file on the device.
- Keep chapters in a private offline library.
- Search saved chapters, mark favorites, and delete downloads.
- Adjust reading text size and switch the reader between light and dark themes.
- Export the current chapter as an HTML file using Android's system file picker.
- Build a debug APK automatically with GitHub Actions.

The app stores chapter text/markup for offline use. Images and other resources hosted remotely may still require an internet connection.

## Build

The project uses Android Gradle Plugin 8.7.3, Gradle 8.9, and Java 17:

```sh
gradle assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. On GitHub, open **Actions**, select the successful **Build APK** run, then download the `chapter-reader-apk` artifact.

## Use on Android

1. Enter a chapter page HTTPS URL and tap **খুলুন**.
2. Tap **অফলাইনে রাখুন** to add it to the app's offline library.
3. Use **ডিভাইসে রপ্তানি** to choose a device location and save an `.html` copy.
4. Open downloaded chapters from **অফলাইন লাইব্রেরি**, or use **ডিভাইসের ফাইল খুলুন** to read an existing HTML/text file.

Some sites block automated requests, require sign-in, or render chapter content with JavaScript. Those pages may not load correctly in this first version.
