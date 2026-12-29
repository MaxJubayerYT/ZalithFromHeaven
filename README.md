<div align="center">
    <img width="256" src="ZalithLauncher/src/main/res/drawable/app_name_title.png"></img>
</div>

<div align="center">

[![CI](https://github.com/MaxJubayerYT/ZalithFromHeaven/actions/workflows/ci.yml/badge.svg)](https://github.com/MaxJubayerYT/ZalithFromHeaven/actions/workflows/ci.yml)
![Downloads](https://img.shields.io/github/downloads/MaxJubayerYT/ZalithFromHeaven/total)

</div>

- <a href="/README_ZH_CN.md">简体中文</a>丨<a href="/README-ZH_TW.md">繁體中文</a>
- **ZalithFromHeaven** is an independent fork of [Zalith Launcher](https://github.com/ZalithLauncher/ZalithLauncher), itself based on [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher). It runs [Minecraft: Java Edition](https://www.minecraft.net/) on Android devices.
- ZalithFromHeaven aims to enhance user experience by redesigning the app interface, adding more practical features, and lowering the barrier to entry, making it easier for more people to enjoy Minecraft.

> [!NOTE]
> This is a community fork, just like PojavLauncher is developed based on [Boardwalk](https://github.com/zhuowei/Boardwalk). The upstream projects are [ZalithLauncher](https://github.com/ZalithLauncher/ZalithLauncher) (official website [zalithlauncher.cn](https://zalithlauncher.cn) — note the `.cn` domain, please be careful to distinguish it from impostor sites) and [ZalithLauncher 2](https://github.com/ZalithLauncher/ZalithLauncher2). All upstream credits and licenses are preserved below.

<h2 align="center">New Features</h2>

- [x] Refactored app layout for improved aesthetics and usability.
- [x] Built-in simple file manager to eliminate worries about Android permission restrictions!
- [x] Better version management, customizable game directory location, allowing settings in external storage directories.
- [x] Add more renderers, with support for renderer plugins!
- [x] Download Mods, ModPacks, resource packs, saves, and shader packs directly within the launcher!
- [x] Customizable virtual mouse icon and launcher background image.
- [x] Light and dark themes available.
- [x] And more features!

<h2 align="center">ZalithFromHeaven additions</h2>

- [x] Material 3 Expressive-inspired theme foundation (brand palette, expressive shapes, dynamic color on Android 12+) applied across the launcher, plus a morphing loading indicator on the splash screen.
- [x] Ely.by account support (OAuth sign-in, encrypted token storage, authlib-injector launch) alongside Microsoft, local and external Yggdrasil accounts.
- [x] Skin &amp; cape manager: full model preview (classic/slim), local skin import, cape preview, and skin upload for Microsoft accounts.
- [x] Centralized content managers for resource packs, shader packs and worlds (enable/disable, import, delete, world info read from `level.dat`), plus mod information on long-press in the mods screen.
- [x] Renderer Plugin V2 support (ZalithLauncher2-style JSON configs, `**|​` native paths, typed env entries, min/max Minecraft version filtering, import-time validation) on top of the existing plugin system.
- [x] Task manager button in the top bar (next to download/settings, with a running-count badge) showing live and recently finished background tasks.
- [x] Theme manager ported from Copper: wallpaper dynamic colors, 10 preset palettes, and a custom color picker (hue + accent lightness + background darkness) — all generated Material 3 tonal palettes, applied live without reboot.
- [x] Material 3 Expressive widget styles throughout (tall pill buttons, tonal cards, chips, switches, sliders, thick progress bars) and morphing loading indicators on splash/download screens.
- [x] Offline account skin support: local accounts' skins/capes are served to the game by a loopback skin server via authlib-injector, with a local skin library in the skin manager.
- [x] Content managers gained per-version switching and content icons (pack/world/mod embedded icons).
- [x] Rebuilt GitHub Actions CI: keyless debug builds on push/PR with APK artifacts, manual signed release workflow.

<h2 align="center">Screenshots</h2>

![Screenshot1](/.github/images/Screenshot_Launcher_Light_EN_US.jpg)
![Screenshot2](/.github/images/Screenshot_Launcher_Dark_EN_US.jpg)
![Screenshot3](/.github/images/Screenshot_Game_EN_US.jpg)

<h2 align="center">License</h2>

- ZalithFromHeaven (and the upstream Zalith Launcher it is forked from) is open source under the GPL v3 license. See [LICENSE](LICENSE).

<h2 align="center">Special Thanks</h2>

This project uses several useful code libraries. Special thanks to them!

#### Code Libraries Used by PojavLauncher

>- [Boardwalk](https://github.com/zhuowei/Boardwalk) (JVM Launcher): Unknown license / [Apache License 2.0](https://github.com/zhuowei/Boardwalk/blob/master/LICENSE) or GNU GPLv2.
>- Android Support Library: [Apache License 2.0](https://android.googlesource.com/platform/prebuilts/maven_repo/android/+/master/NOTICE.txt).
>- [GL4ES](https://github.com/PojavLauncherTeam/gl4es): [MIT License](https://github.com/ptitSeb/gl4es/blob/master/LICENSE).
>- [OpenJDK](https://github.com/PojavLauncherTeam/openjdk-multiarch-jdk8u): [GNU GPLv2 License](https://openjdk.java.net/legal/gplv2+ce.html).
>- [LWJGL3](https://github.com/PojavLauncherTeam/lwjgl3): [BSD-3 License](https://github.com/LWJGL/lwjgl3/blob/master/LICENSE.md).
>- [LWJGLX](https://github.com/PojavLauncherTeam/lwjglx) (LWJGL2 API compatibility layer for LWJGL3): Unknown license.
>- [Mesa 3D Graphics Library](https://gitlab.freedesktop.org/mesa/mesa): [MIT License](https://docs.mesa3d.org/license.html).
>- [pro-grade](https://github.com/pro-grade/pro-grade) (Java Sandbox Security Manager): [Apache License 2.0](https://github.com/pro-grade/pro-grade/blob/master/LICENSE.txt).
>- [bhook](https://github.com/bytedance/bhook) (For exit code capture): [MIT License](https://github.com/bytedance/bhook/blob/main/LICENSE).
>- [libepoxy](https://github.com/anholt/libepoxy): [MIT License](https://github.com/anholt/libepoxy/blob/master/COPYING).
>- [virglrenderer](https://github.com/PojavLauncherTeam/virglrenderer): [MIT License](https://gitlab.freedesktop.org/virgl/virglrenderer/-/blob/master/COPYING).

#### Additional Code Libraries Used by Zalith Launcher

>- [HMCL](https://github.com/HMCL-dev/HMCL) (uses some source code): [GPL-3.0 License](https://github.com/HMCL-dev/HMCL/blob/main/LICENSE)
>- [CommonMark](https://github.com/thephpleague/commonmark) (for rendering Markdown text): [BSD-3-Clause License](https://github.com/thephpleague/commonmark/blob/2.5/LICENSE)
>- [AndroidViewAnimations](https://github.com/daimajia/AndroidViewAnimations) (uses part of the animation source code): [MIT License](https://github.com/daimajia/AndroidViewAnimations/blob/master/License)
>- [TapTargetView](https://github.com/KeepSafe/TapTargetView) (for creating onboarding guides): [Apache License 2.0](https://github.com/KeepSafe/TapTargetView/blob/master/LICENSE)
>- [MojoLauncher](https://github.com/MojoLauncher/MojoLauncher) (Ely.by OAuth flow adapted for the Ely.by account provider): [GPL-3.0 License](https://github.com/MojoLauncher/MojoLauncher/blob/main/LICENSE)
>- [ZalithLauncher 2](https://github.com/ZalithLauncher/ZalithLauncher2) (Renderer Plugin V2 config format and Material 3 design references): [GPL-3.0 License](https://github.com/ZalithLauncher/ZalithLauncher2/blob/main/LICENSE)
>- [CopperLauncher/Copper-Android](https://github.com/CopperLauncher/Copper-Android) (theme manager + generated tonal palettes, expressive widget styles, offline local skin server and skin library, content icons — adapted): [LGPL-3.0 License](https://github.com/CopperLauncher/Copper-Android/blob/main/LICENSE)
