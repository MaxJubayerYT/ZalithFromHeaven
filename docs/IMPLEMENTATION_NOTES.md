# ZalithFromHeaven — implementation notes

This document records what was implemented per phase of the development
specification, the architectural decisions behind it, and known limitations.
Code was written without a local build in this environment; the maintainer
builds/pushes and validates on GitHub Actions / device.

## Phase 2 — CI / build infrastructure

- Replaced the broken `.github/workflows/android.yml` (gated to the upstream
  owner, required upstream signing secrets) with two workflows:
  - `ci.yml` — push to `main` / PR / manual dispatch. **Keyless debug build**:
    JDK 17 (Temurin), pinned Android SDK `android-34`, build-tools `34.0.0`,
    NDK `25.2.9519653` (matches `ndkVersion`/`compileSdk` in
    `ZalithLauncher/build.gradle.kts`), Gradle wrapper validation + caching,
    builds `jre_lwjgl3glfw` (Java 8 toolchain) then
    `ZalithLauncher:assembleDebug -Darch=…`, verifies APK output, uploads
    `ZalithFromHeaven-debug-<arch>-<sha>` artifacts. No secrets required
    (`CURSEFORGE_API_KEY` optional).
  - `release.yml` — manual dispatch only, matrix over all ABIs, variants
    `release` / `proguardNoDebug`. Requires repository secrets
    `KEYSTORE_BASE64` (base64 `.jks`), `KEYSTORE_PASSWORD`, optionally
    `KEYSTORE_KEY_PASSWORD` / `KEY_ALIAS`. Fails fast with a clear error when
    secrets are missing. Set your keystore up later; debug builds never need it.
- `settings.gradle.kts`: foojay toolchain resolver so the Java 8 toolchain of
  `:jre_lwjgl3glfw` auto-provisions anywhere only JDK 17 is installed.
- `ZalithLauncher/build.gradle.kts`: release signing reads
  `KEYSTORE_PASSWORD` / `KEYSTORE_KEY_PASSWORD` / `KEY_ALIAS` / `KEYSTORE_FILE`
  env vars with fallback to the legacy `MOVTERY_KEYSTORE_PASSWORD` setup.

## Phase 3 — Branding & UI foundation

- User-visible name is now **Zalith From Heaven** (`launcher_app_name`);
  APK file names are `ZalithFromHeaven-…`. The internal `launcher_name`
  property is intentionally unchanged: it doubles as the on-disk game
  directory name on pre-API29 devices, and changing it would orphan existing
  installs' data.
- New adaptive launcher icon (vector "Z" + chevron foreground, deep-teal
  gradient background, monochrome themed-icon layer) and regenerated
  `app_name_title.png` logo. Upstream credits/attribution preserved.
- Material 3 foundation in `res/values/styles.xml` (+ night): `AppTheme`
  parent is now `Theme.Material3.DayNight.NoActionBar` with a full teal
  tonal palette wired to `colorPrimary` / surface-container / outline /
  error roles and expressive shape appearances (12/16/24/28dp). Existing
  custom palette names (`background_app`, `background_menu_top`, …) were
  retuned to the same palette, so every existing screen restyles coherently
  without rewriting each layout. Card/button/dialog/edit-box corner radii
  bumped to expressive values.
- Dynamic color (Android 12+ wallpaper palette) for Material components via
  `DynamicColors.applyToActivityIfAvailable` in `BaseActivity`; custom-color
  layouts keep the brand palette.
- `MorphingLoadingView`: Material 3 Expressive-style morphing loading
  indicator (circle → rounded square → sparkle) on the splash screen.

## Phase 4 — Full UI modernization

The View system (no Compose) is retained. Modernization is delivered through
the shared theme/palette/shapes above (applied to home, settings, dialogs,
account/version/download screens alike) plus the Material components used by
all new screens (MaterialCardView, MaterialButton, SwitchMaterial, FAB,
BottomSheetDialog, LinearProgressIndicator).

## Phase 5 — Content management

- Mods: existing `ModsFragment` kept (import/enable/disable/delete/download);
  long-press now shows parsed mod info (name/id/version/authors/description/
  status) via the existing `ModParser`.
- New `ContentManageFragment` for resource packs, shader packs and worlds
  (entry points are the existing Version Manager shortcuts):
  - list with size/date; worlds show the name/gamemode/last-played parsed
    from `level.dat` (`feature/world/LevelDatParser.kt`, minimal NBT reader),
  - enable/disable: packs/shaders toggle the `.disabled` suffix; worlds move
    between `saves/` and `saves_disabled/`,
  - import from storage (zip), world archives are validated (`level.dat`
    must exist, wrapper-folder archives are unwrapped) and invalid archives
    are rejected with an error instead of leaving broken entries,
  - delete with confirmation. Download button jumps to the existing
    Modrinth/CurseForge download screens.

## Phase 6 — Accounts, Ely.by, skins & capes

- Ely.by provider (`feature/accounts/elyby/ElyByAuth.kt`), adapted from
  MojoLauncher's GPL-3.0 Ely.by OAuth implementation (credited in README):
  WebView authorization (`ElyByLoginFragment`) → code exchange at
  `account.ely.by/api/oauth2/v1/token` → profile from
  `account.ely.by/api/account/v1/info`. Launching uses the existing
  authlib-injector path with Ely (`otherBaseUrl`), `user_type=mojang`.
- Token security: the refresh token is stored only in
  `utils/security/SecureTokenStore.kt` (AES-256/GCM, AndroidKeyStore key);
  the access token is kept in the transient `MinecraftAccount.elyAccessToken`
  field (never serialized) and refreshed before launch. Deleting an Ely
  account also wipes its stored refresh token. Existing providers'
  on-disk formats were not changed.
- Skin/cape manager (`SkinManageActivity` + `SkinPreviewView`, entered from
  the skin button on each account row):
  - full front-model preview (classic/slim, hat/body overlays, cape behind
    torso), slim auto-detection with manual override, import of 64×64 /
    legacy 64×32 skins with size validation,
  - apply: Microsoft via the official Minecraft profile-skins API (after a
    normal token refresh); Local accounts write the launcher-local skin file;
    Ely.by/external providers have no public upload API for this client, so
    the UI says so and links to the provider website instead of showing a
    dead button,
  - cape preview from the profile textures; `SkinFileDownloader` now also
    downloads the cape texture (`<uuid>_cape.png`). Ely.by skins are fetched
    from `skinsystem.ely.by` for preview when not cached.

## Phase 7 — Renderer Plugin V2

Existing renderer/plugin architecture is preserved (built-ins untouched).
Added on top, following the ZalithLauncher2 V2 format:

- APK plugins: meta-data `fclPlugin_V2` string-resource JSON is parsed in
  `RendererPluginManager.parseApkPluginV2` (displayName/rendererId/
  rendererGLPath/rendererEGLPath/dlopenLibPaths/typed env/minMCVer/maxMCVer),
  `**|​` paths resolve against the plugin's `nativeLibraryDir`, typed env
  entries fold to their defaults.
- Local zip plugins: `RendererConfig` accepts V2 fields and
  `parseLocalPlugin` normalizes V1/V2 into the same effective model.
- Compatibility: `RendererInterface.getMinMCVersion()/getMaxMCVersion()`
  (default null for built-ins) filter the per-version renderer picker via
  `Renderers.getCompatibleRenderers(context, mcVersion)`; existing device
  checks (Vulkan/Zink) unchanged. `JREUtils` now accepts absolute GL/dlopen
  paths (V2) as well as basenames (V1).
- Import validation: local plugin import verifies the device ABI libs and
  GL library exist and fails with the reason instead of the plugin being
  silently deleted on next load (the delete-on-load safety net remains for
  manually copied folders). Plugin info (version, MC range, env count) is
  shown in the local plugin manage dialog, which also handles removal.

## Phase 8 — Task manager & modern Minecraft support

- The bottom `ProgressLayout` bar is replaced by a FAB with a running-task
  count badge (`activity_launcher.xml` / `LauncherActivity`). It opens
  `TaskManagerDialog` (bottom sheet) listing live tasks (label, message,
  real progress %) and recently finished ones. State comes from the existing
  `ProgressKeeper` registry, extended with a snapshot API and a capped
  finished-history. Background `Task`s have no cancellation handle today, so
  the panel honestly shows no cancel buttons (documented in the panel text).
- Java runtime selection was already data-driven from each version JSON
  (`javaVersion.majorVersion` → nearest installed runtime ≥ required, with
  per-version override winning). `LaunchGame.getRuntime` now falls back to
  the newest installed runtime with a clear log line when no installed
  runtime satisfies a newer Minecraft's Java requirement, instead of
  silently using an unsuitable default.
- Version manifest fetching (`AsyncVersionList`) gained a BMCLAPI mirror
  fallback when the Mojang endpoint is unreachable, and download/parse
  failures fall through to the next mirror / on-disk cache instead of
  aborting with an empty list. Newer version JSON schema additions are
  tolerated by Gson as before; bundled runtimes include JRE 8/17/21/25.

## App version & in-app updates

- App version is **1.0.0** (`launcher_version_code=10000`,
  `launcher_version_name=1.0.0` in `ZalithLauncher/gradle.properties`).
  Note this is a lower versionCode than upstream's last builds, so Android
  will not update-install it over an upstream-signed install (different
  signing key prevents that anyway) — fresh installs are unaffected.
- The in-app updater now obeys this repository:
  - it reads `launcher_version.json` from the root of this repo via
    `api.github.com/repos/MaxJubayerYT/ZalithFromHeaven/contents/`
    (`UrlManager.URL_GITHUB_HOME`), and
  - downloads APKs from `releases/download/<versionCode>/ZalithFromHeaven-<versionName>[-<abi>].apk`
    on this repo (`UpdateUtils.getDownloadUrl`).
  - To publish an update: bump `version_code`/`version_name` in both
    `launcher_version.json` and `gradle.properties`, create a GitHub Release
    whose tag is the new versionCode, and attach the build APKs with the
    names above (the release workflow's artifacts match these names).

## Known limitations / follow-ups

- No local compile was run in the authoring environment (per maintainer
  instruction); first GitHub Actions build may surface small compile issues
  to fix forward.
- Ely.by skin upload and cape upload are provider limitations (see above),
  not missing UI.
- Task cancellation would require threading a cancellation handle through
  `Task`/`MinecraftDownloader`; intentionally not faked.
- Release signing secrets are the maintainer's to create
  (`KEYSTORE_BASE64` etc.); debug CI builds need no secrets.
