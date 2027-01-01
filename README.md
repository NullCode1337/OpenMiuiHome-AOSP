# OpenMiuiHome

An open-source HyperOS system launcher rewritten in Kotlin, Jetpack Compose, and AGSL.

By default, it mirrors Xiaomi's official native (Rust + Flutter) system launcher, recreating the home screen, widgets, system gestures, and recents. It also includes an optional iOS appearance powered by [Glasmio](https://github.com/NEORUAA/Glasmio) in Home settings, with full phone and tablet support.

[Download prerelease](https://github.com/NEORUAA/OpenMiuiHome/releases/tag/prerelease) · [Report an issue](https://github.com/NEORUAA/OpenMiuiHome/issues/new/choose) · [AGPL-3.0 License](LICENSE)

---

## Miuix (Default · Native HyperOS Recreation)

Built against the official Rust + Flutter native system launcher (currently synced to `8.01.03.1675`) to reproduce its interactions and visual details. The UI uses Miuix Glass, Miuix Icons, and Kyant continuous corners, while window transitions connect directly to native Android APIs and system gestures.

<p align="center">
  <a href="docs/media/showcase.mp4"><img src="docs/media/preview.webp" width="23%" alt="HyperOS default appearance phone demo" title="Click to view original phone recording (MP4)"></a>
  <a href="docs/media/pad-home.webp"><img src="docs/media/pad-home.webp" width="34%" alt="HyperOS default appearance tablet home screen" title="Click to view full image"></a>
  <a href="docs/media/pad-settings.webp"><img src="docs/media/pad-settings.webp" width="34%" alt="HyperOS default appearance tablet settings" title="Click to view full image"></a>
</p>

<sub>Click any preview image to view the original recording or full-size screenshot.</sub>

- **Home Screen & Organization**: Classic, drawer, and simple modes; page management, pinch-to-edit, global search, -1 screen switching, icon sizing, icon-label-free mode, direct launch of exposed apps in large folders, and standalone/collapsed badges.
- **Widgets**: Standard Android AppWidgets and Xiaomi MAML dynamic widgets, including widget stack switching and editing, gallery photo selection, and cross-size resizing.
- **Gestures & Recents**: App open/close animations linked to system navigation gestures, interruptible parallel animations, horizontal swipe app switching, multiple recents card layouts, split screen, and floating windows.
- **Tablets & Large Screens**: Adaptive portrait/landscape layouts, tablet Dock, workstation mode, and multi-window interactions.

> This project is under active development. Some MAML content, system navigation, and multi-window features depend on the corresponding HyperOS version and system service permissions.

## iOS Appearance (Optional · Glasmio)

Switch to the iOS appearance at any time in **Home settings → Appearance style**. UI controls, Liquid Glass refraction materials, and symbol icons are powered by [Glasmio](https://github.com/NEORUAA/Glasmio), while layouts, animations, and gestures are independently rebuilt on Android following iOS / iPadOS 27 SpringBoard specifications.

When switching themes, the iOS layout is stored separately so switching back to the default does not affect your existing HyperOS icon positions, folder contents, or widget bindings.

<p align="center">
  <a href="docs/media/ios-phone.mp4"><img src="docs/media/ios-phone-preview.webp" width="23%" alt="iOS appearance phone demo" title="Click to view original phone recording (MP4)"></a>
  <a href="docs/media/ios-pad.mp4"><img src="docs/media/ios-pad-preview.webp" width="69%" alt="iOS appearance tablet demo" title="Click to view original tablet recording (MP4)"></a>
</p>

- **Phones**: 4×6 grid and bottom Dock (auto-hides the gesture pill, preserves 3-button navigation), bottom search pill and draggable page indicator, pull-down Spotlight, last-page App Library (progressive header blur and category expansion), continuously morphing glass folders, and stacked widget editing.
- **Tablets**: iPad-style floating Dock (pinned apps + recent apps + App Library shortcut, also invokable over apps), four-column App Library with wave expansion, centered floating Spotlight, and dual-row recents view.
- **Animations & Interactions**: Unlock icon fly-in, Genie mesh-warp app open/close, responsive interruptible recents switching, and gesture rebound. See [iOS theme documentation](docs/ios-theme.md) for implementation details.

---

## Installation

Requires **Android 15 (API 35)** or later. Two build flavors are provided:

| Flavor | Package Name | Description |
| --- | --- | --- |
| `system` | `com.miui.home` | Replaces the system launcher with full integration for HyperOS gestures, navigation, and recents; used by default in prereleases |
| `standalone` | `io.github.neoruaa.openhome` | Installs alongside the stock launcher; suitable for previewing the UI or debugging layouts |

The `system` flavor is signed with an independent project key. Replacing the system launcher requires a system that permits updating it with that signature and granting the required permissions. Back up your original APK and layout before replacing it; if you just want to try the interface first, build the `standalone` flavor.

## Building Locally

Requirements match the [CI workflow](.github/workflows/main.yml):

- **JDK 21**
- **Android SDK**: Platform 37.1, Platform 37.2, Build Tools 37.0.0
- **NDK / CMake**: NDK `27.1.12297006`, CMake `3.22.1`

After configuring `ANDROID_HOME` (or setting `sdk.dir` in `local.properties`), clone the `main` branch of [Glasmio](https://github.com/NEORUAA/Glasmio) into a sibling `Glasmio` directory next to this repository (or specify another path via `glasmio.sourceDir` in `local.properties`):

```sh
./gradlew :app:assembleStandaloneDebug
./gradlew :app:testSystemDebugUnitTest
./gradlew :app:assembleSystemRelease
```

Built APKs are placed in the corresponding flavor directory under `app/build/outputs/apk/`.

## Contributing

Changes should preserve the completeness and stability of the default HyperOS launcher; third-party enhancements and optional themes must stay behind separate boundaries. Before opening a PR, please review [CONTRIBUTING.md](CONTRIBUTING.md) and [AGENTS.md](AGENTS.md), and include baseline regression results and the AI usage disclosure from the PR template.

## Acknowledgments

OpenMiuiHome is directly or indirectly built on the following open-source projects. Thanks to all authors and community contributors:

- [Miuix](https://github.com/compose-miuix-ui/miuix): HyperOS-style UI components, preference widgets, glass materials, and icons.
- [Glasmio](https://github.com/NEORUAA/Glasmio): Liquid Glass rendering, controls, navigation bars, settings screens, and SF Symbols support for the optional iOS appearance; also credits upstream projects such as [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), [SFCompose](https://github.com/Nevodev/SFCompose), and [Reorderable](https://github.com/Calvin-LL/Reorderable) (see [Glasmio third-party notices](https://github.com/NEORUAA/Glasmio/blob/main/THIRD_PARTY_NOTICES.md)).
- [Shapes](https://github.com/Kyant0/Shapes) & [Capsule](https://github.com/Kyant0/Capsule) ([Kyant](https://github.com/Kyant0)): Continuous-corner geometry for folders, cards, and search bars.
- [Kotlin](https://github.com/JetBrains/kotlin) & [AndroidX](https://github.com/androidx/androidx): Jetpack Compose UI, gesture framework, and Palette icon color extraction.
- [Lottie for Android](https://github.com/airbnb/lottie-android) & [AndroidSVG](https://github.com/BigBadaboom/androidsvg): Vector animation playback and SVG illustration rendering.
- [gRPC Java](https://github.com/grpc/grpc-java) & [Protocol Buffers](https://github.com/protocolbuffers/protobuf): Binder IPC and home layout migration serialization.
- [JUnit 4](https://github.com/junit-team/junit4): Unit tests for layout, gesture, and animation logic.

## License

This project is licensed under the [GNU Affero General Public License v3.0](LICENSE) (`AGPL-3.0-only`). You can also view the full text offline in-app under **Home settings → About → Open-source licenses**.

OpenMiuiHome is an independent community project. HyperOS, MIUI, iOS, and related trademarks and stock assets belong to their respective owners. Third-party dependencies and the Gradle Wrapper remain under their respective licenses.
