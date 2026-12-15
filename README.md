# WikiReader for Android

**This is an independent continuation fork of [nsh07/WikiReader](https://github.com/nsh07/WikiReader).**
[MANICX100](https://github.com/MANICX100) maintains this fork. It carries forward the original
Wikipedia reader with improvements to article rendering, image loading and reading on foldable devices.

[![Release](https://img.shields.io/github/v/release/MANICX100/WikiReader-fork)](https://github.com/MANICX100/WikiReader-fork/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/MANICX100/WikiReader-fork/total)](https://github.com/MANICX100/WikiReader-fork/releases)
[![Android CI](https://github.com/MANICX100/WikiReader-fork/actions/workflows/android.yml/badge.svg)](https://github.com/MANICX100/WikiReader-fork/actions/workflows/android.yml)
[![Android 8.0 or newer](https://img.shields.io/badge/Android-8.0%2B-237946)](app/build.gradle.kts)
[![Kotlin 2.2.20](https://img.shields.io/badge/Kotlin-2.2.20-7043bf)](gradle/libs.versions.toml)
[![GPLv3](https://img.shields.io/badge/license-GPLv3-blue)](LICENSE)

## Install the fork

On Android 8.0 or newer, download [the v6 APK](https://github.com/MANICX100/WikiReader-fork/releases/download/v6/app-debug.apk)
and open it on your device. Android may ask you to allow installs from your browser or file manager.

This debug-signed build uses `org.nsh07.wikireader.fork`. It can sit alongside the
[original WikiReader on F-Droid](https://f-droid.org/packages/org.nsh07.wikireader/).
The two apps keep separate settings and saved articles. Keep the original installed if you still
need its offline library.

## What changed in this fork

- **Notes and citations.** Open explanatory notes separately from references. Both lists reuse
  data from the article and display entries as you scroll, without another network request.
- **Article layout.** TV episode tables and introductory notes now appear in the article.
  The reading layout adjusts when you resize a window or unfold your device.
- **Images.** Photos keep their full frame. Large images use Wikimedia previews to limit
  memory use during decoding.

## Reading with WikiReader

Search Wikipedia in over 300 languages, browse the daily feed or open a random article.
Save articles for offline reading, switch to text-only mode to reduce data use and adjust
the font size and color scheme to suit your screen.

[Browse screenshots from the original project](fastlane/metadata/android/en-US/images/phoneScreenshots)

## Build and test

Use JDK 21 and install Android SDK Platform 36, NDK 27.3.13750724 and CMake 3.22.1
through Android Studio's SDK Manager. Set `ANDROID_HOME` to your SDK directory.
From the repository root, run

```sh
./gradlew -PstandaloneFork :app:assembleDebug :app:testDebugUnitTest
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
The `standaloneFork` property gives the debug build its separate application ID.
A local signing key may differ from the one used for the published APK.

With a test device connected and USB debugging enabled, run

```sh
./gradlew -PstandaloneFork :app:connectedDebugAndroidTest
```

## Credits and license

Thanks to [nsh07 and the original contributors](https://github.com/nsh07/WikiReader/graphs/contributors)
for WikiReader, and to the Wikipedia editors and Wikimedia volunteers who make the articles available.

The app is distributed under the [GNU General Public License v3.0](LICENSE).
Wikipedia articles and media retain their respective licenses.
