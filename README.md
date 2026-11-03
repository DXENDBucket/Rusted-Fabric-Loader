# Rusted Fabric Loader

This repository provides the Rusted Fabric Loader GameProvider along with supporting build scripts. The loader expects the Fabric runtime libraries and the compiled GameProvider jars to be available at launch time.

Current compatibility baseline:

- Rusted Warfare `1.15`
- Rusted Fabric Loader `0.5.6` / API `0.3.33`
- mappings `1.1 FINAL` (mapping-only completion + executable gate)
- Java bytecode level `13`

The public API is still experimental while mappings are being completed. See [API.md](docs/API.md) for lifecycle, threading, cancellation, and compatibility rules.

> [!WARNING]
> Java mods are executable code loaded with the game/Loader's permissions. Unknown third-party
> mods can access files or the network, damage saves, expose private data, or compromise the device.
> Install only code you trust, keep backups, and read the full bilingual
> [security and third-party content disclaimer](DISCLAIMER.md).

The active Android direction is the PC-edition port: import user-owned Steam files and run the same
Fabric/Knot stack inside a Loader-owned ARM64 JVM. Retired Android-APK patch/Xposed work is archived
under `legacy/`. Both active hosts use the same API and ordinary Fabric-style Jar mods.
See [PROJECT_STATUS.md](docs/PROJECT_STATUS.md) for maintained modules, build gates, local-only
inputs, and the current PC-port execution boundary.

## Launching with a custom script
The following Windows batch script demonstrates how to start the client using prebuilt artifacts from the repository. It assumes the `clean build copyFabricRuntime` Gradle task has been run so that all required Fabric jars are available.

```bat
@echo off
setlocal

set "JAVA_EXE=jvm64\bin\java"
set "HEAP_OPTS=-Xmx4096M"

rem Fabric Loader and libs
set "FABRIC_CP=fabric-libs/*"

rem GameProvider
set "GP_CP=rusted-fabric-loader/*"

set "CLASSPATH=%FABRIC_CP%;%GP_CP%"

%JAVA_EXE% %HEAP_OPTS% ^
  -Dfile.encoding=UTF-8 ^
  -cp "%CLASSPATH%" ^
  net.fabricmc.loader.impl.launch.knot.KnotClient ^
  %*

endlocal
pause
```

- `fabric-libs` should contain all jars produced by `copyFabricRuntime`.
- `rusted-fabric-loader` should contain the GameProvider jars from the build output.

Adjust `JAVA_EXE` and memory options as needed for your environment.

For authorized local compatibility with an external project whose Mixins use another mapping
namespace, see [Local external Mixin compatibility](docs/EXTERNAL_MIXIN_COMPATIBILITY.md). The
bridge consumes user-supplied inputs and never adds the external code, mappings, or game files to
this repository or an RFL distribution.

## Installing into a game directory
For player distribution, build the graphical, game-free Windows installer:

```bat
set "JAVA_HOME=C:\Program Files\Java\jdk-17"
set "PATH=%JAVA_HOME%\bin;%PATH%"
gradlew.bat windowsInstaller
```

The single executable is written to
`installer/windows/build/dist/Rusted-Fabric-Installer-<version>.exe`. It locates or asks for an
existing Rusted Warfare directory and installs a small EXE launcher plus a BAT fallback. Rusted
Fabric API and Java Mod Menu are selected by default; INI Essentials, Performance Profiler, and
Vulkan Mod are optional. The installer
never embeds the game, `game-lib.jar`, an APK, or the example mod, and preserves unrelated files in
`javamods`. See [`installer/windows/README.md`](installer/windows/README.md).

For a local `CN=EndXiom` Authenticode development build, use:

```bat
gradlew.bat windowsInstallerEndXiomDevSigned
```

This self-signed flavor proves that artifacts came from the same local signing key, but it does not
establish public Windows or SmartScreen trust. See [`docs/CODE_SIGNING.md`](docs/CODE_SIGNING.md).

To build both player installers, the independently installable official mods, the current INI
Essentials code table, and `SHA256SUMS.txt` into one QQ/GitHub-ready directory, run from a clean
revision:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/prepare-release-output.ps1
```

The versioned output is written to `release-output/v<loader-version>/`. The Android artifact uses
an uppercase `.APK` extension for direct community-file distribution. Vulkan Mod is included as an
independent artifact and in the Android launcher; Strategic AI and Example Mod remain development
artifacts and are intentionally excluded from this player bundle.

To package only the Windows update with the unsigned installer (no Android SDK or local signing
certificate required), use JDK 17 or 21 and run:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/prepare-release-output.ps1 -Platform Windows -UnsignedWindows
```

Add `-SkipBuild` only after the corresponding installer and distribution checks have passed for
the current revision. This produces the Windows installer, official runtime mod Jars, the INI
reference workbook, and `SHA256SUMS.txt` in the same versioned output directory.
For an unsigned Android verification artifact awaiting the original release key, use
`-UnsignedAndroid` with the default `All` platform. Its filename explicitly contains `UNSIGNED`;
sign it with the original key before distribution as an installable update.

For development-only direct installation, use `installToGameDir` to build and install the loader
artifacts into an existing Rusted Warfare directory:

```bat
set "JAVA_HOME=C:\Program Files\Java\jdk-17"
set "PATH=%JAVA_HOME%\bin;%PATH%"
gradlew.bat installToGameDir -PgameDir="C:\Games\Rusted Warfare"
```

The task creates or updates:

```text
fabric-libs/
rusted-fabric-loader/
javamods/
run-rusted-fabric.bat
```

The development Example Mod is not installed in a normal test environment. Enable it only for an
explicit API-probe session:

```bat
gradlew.bat installToGameDir -PgameDir="C:\Games\Rusted Warfare" -PinstallExampleMod=true
```

This preserves unrelated files in `javamods`. A normal install removes an old Example Mod and older
versioned API/provider jars so Fabric does not discover stale loader-owned components. Performance
Profiler, INI Essentials, and Strategic AI are likewise opt-in for this development task through
their corresponding `-Pinstall...=true` properties.

## Editable Java mod workspaces

Java-mod authors can load an exploded mod directly from `<gameDir>/javamods-dev`, which the Windows
installer creates but never manages or deletes. Each immediate
child directory containing `fabric.mod.json` is a development workspace. A workspace with the same
Fabric ID as a packaged mod in `javamods` overrides that Jar for the current launch, so Fabric never
sees duplicate candidates. To keep an IDE project elsewhere, create a UTF-8
`javamods-dev/<name>.link` text file containing exactly one absolute or link-file-relative project
directory. Symbolic links are deliberately neither required nor followed.

Editable assets remain ordinary files below that workspace and can be opened through
`ModResources.forMod(...)`. The API's `DevelopmentReloads.reloadInPlace()` first invokes the game's
native sandbox unit reload, which migrates live custom-unit instances without leaving the match,
then runs registered `ModResourceReloaders` through their prepare/apply transaction. Java Mod Menu
exposes the same operation as **Reload units/resources**. On Windows, stable data-file changes are
also detected by bounded polling; `.java`, `.class`, `.jar`, Gradle, and Git files are ignored
because changing classes or Mixins still requires a restart.

The editable Java mod source workspace is desktop-only. Android loads packaged Java mods from the
public `Internal storage/rustedWarfare/javamods` directory, but does not prepare or scan
`javamods-dev`; this keeps shared-storage setup independent of development-only files.

A workspace can also own an editable native INI content pack. Declare a dedicated directory in the
workspace's `fabric.mod.json`:

```json
{
  "custom": {
    "rusted_fabric:development": {
      "nativeContentRoot": "native-content"
    }
  }
}
```

`native-content` must stay inside the workspace, must not be a symbolic link, and must contain
`mod-info.txt`. At launch the Loader safely mirrors it to the immediate native mod directory
`mods/units/rfl-dev-<mod_id>`. Only directories carrying the Loader's matching ownership marker are
ever updated, cleaned, or removed. `DevelopmentReloads.reloadInPlace()` and Java Mod Menu's
**Reload units/resources** synchronize this mirror before invoking the game's native in-place unit
reload. The original sandbox editor's **Reload units** action uses the same pre-reload mirror sync,
so balancing an INI under the source workspace requires neither a Gradle build nor a game restart.
Removing or disabling the workspace removes its managed mirror on the next launch. This same
copy-based mechanism is used on Windows and Android, so a hybrid Java/INI project needs only one
development workspace and no junction or root access.

## Self-contained hybrid Java mods

A release Java-mod Jar can embed the same native INI content instead of requiring a separate
`.rwmod`. Keep the content below a dedicated archive directory containing `mod-info.txt` and add a
packaged declaration alongside the optional development declaration:

```json
{
  "custom": {
    "rusted_fabric:development": {
      "nativeContentRoot": "native-content"
    },
    "rusted_fabric:native_content": {
      "root": "native-content"
    }
  }
}
```

The build must include that directory in the Java-mod archive. On first launch, the Loader safely
stages it as the managed native mod `rfl-java-<mod_id>`; unchanged archive hashes reuse the existing
copy. Updating, disabling, deleting, or overriding the Java mod updates or removes its managed
native content on the next launch. The Loader refuses path traversal, oversized archives, and
replacement of an unmanaged directory.

INI Essentials is built as an official artifact but is not installed by default yet. Install it for
custom-unit development with:

```bat
gradlew.bat installToGameDir -PgameDir="C:\Games\Rusted Warfare" -PinstallIniEssentials=true
```

Installing it alone remains optional in multiplayer. When a synchronized field is actually used,
the API promotes it to a required matching version for subsequent peer handshakes.

## Mappings
The `src/main/resources/mappings/mappings.tiny` file is packaged into the GameProvider jar at `mappings/mappings.tiny`, the resource path Fabric Loader checks by default.

`game-lib-named.jar` contains remapped game classes, so it is generated locally from a developer's own `game-lib.jar` rather than distributed with the loader. Put `game-lib.jar` in `libs/`, or pass its path with `-PgameLibJar`. Building Vulkan Mod's `GraphicsEngine` bridge also requires the game's `libs/android.jar` copied to the workspace `libs/` directory. Both local game files are ignored by Git.

Run `generateNamedGameJar` to create a development jar at `build/rusted-dev/game-lib-named.jar`:

```bat
set "JAVA_HOME=C:\Program Files\Java\jdk-17"
set "PATH=%JAVA_HOME%\bin;%PATH%"
gradlew.bat generateNamedGameJar
```

With an explicit game jar path:

```bat
gradlew.bat generateNamedGameJar -PgameLibJar=C:\Games\RustedWarfare\game-lib.jar
```

The mappings and output can also be changed:

```bat
gradlew.bat generateNamedGameJar ^
  -PgameLibJar=C:\Games\RustedWarfare\game-lib.jar ^
  -PmappingsTiny=C:\rw-dev\my-mappings.tiny ^
  -PnamedGameJar=C:\rw-dev\game-lib-named.jar
```

Named development launch:

```bat
java ^
  -Drusted.devNamed=true ^
  -Drusted.namedGameJar=build/rusted-dev/game-lib-named.jar ^
  -cp "fabric-libs/*;rusted-fabric-loader/*" ^
  net.fabricmc.loader.impl.launch.knot.KnotClient
```

If you generated the named jar with a custom mappings file, pass the same mappings to Fabric Loader at launch:

```bat
java ^
  -Drusted.devNamed=true ^
  -Drusted.namedGameJar=C:\rw-dev\game-lib-named.jar ^
  -Dfabric.mappingPath=C:\rw-dev\my-mappings.tiny ^
  -cp "fabric-libs/*;rusted-fabric-loader/*" ^
  net.fabricmc.loader.impl.launch.knot.KnotClient
```

Mods compiled against `game-lib-named.jar` can use mapped classes such as `rustedwarfare.core.GameEngine` in this named runtime. Before using those mods with the normal official game jar, remap them back:

```bat
gradlew.bat remapNamedJarToOfficial -PremapInput=path\to\named-mod.jar -PremapOutput=path\to\mod-official.jar
```

Use the same `-PmappingsTiny=...` value when remapping a mod that was compiled with custom mappings.

Mapping coverage is still partial: only classes, methods, and fields present in `mappings.tiny` receive named identifiers. Unmapped game symbols remain in their original names.

Run the repository verification checks after changing mappings or mixins:

```bat
gradlew.bat check
```

`validateMappings` rejects malformed/orphan/duplicate Tiny rows, mapping-count regressions, constructor renames, stale mixin configuration entries, legacy official mixin sources, and non-strict Mixin settings. Semantic evidence and the remaining mapping work are documented under `report/mapping-evidence/`; see [MAPPINGS.md](docs/MAPPINGS.md) for the expected workflow.

For an offline build, point `offlineRuntimeJars` at a directory containing the already resolved Fabric runtime jars. This path is supplied locally and is never stored by the project:

```bat
gradlew.bat build --offline -PofflineRuntimeJars=C:\path\to\fabric-libs
```

Mixin classes should be authored against the named development jar. `RemapJar` remaps both bytecode references and mixin metadata strings in annotations such as `@Mixin(targets)`, `@Inject(method)`, `@Redirect(method)`, and nested `@At(target)` values. The Rusted Fabric API is installed as a remapped official-runtime jar by `installToGameDir`, so its mixin config only lists `*NamedMixin` classes.

To build the API runtime jar directly:

```bat
gradlew.bat :rusted-fabric-api:remapJarToOfficial
```

The maintained runtime foundation currently spans:

```text
rusted-fabric-api          public API, mapped implementation, Mixins, and remapping
official-mods/java-mod-menu  in-game list of loaded Java mods
official-mods/example-mod    development and API contract example
android:jvm-launcher-core  PC game import, ARM64 JVM validation, and launch planning
android/launcher:app       no-root Android UI and isolated JNI JVM/render host
```

The Android launcher does not contain the game or a user Java runtime: it imports both from
user-selected files into app-private storage. User INI mods, maps, and Java mods are exposed in the
shared `rustedWarfare` directory for normal Android file managers and made available to the game
through an Android-only path bridge. Windows and Android then execute the same desktop game,
Fabric runtime, API Jar, Mixins, and
mod format. Retired native-APK code is excluded from all active Gradle builds.

## Licensing

The Loader, API, shared JVM modules, and official mods are licensed under Apache License 2.0. The
final Android launcher application under `android/launcher` is a separate GPL-3.0 distribution so
it can comply with the GPL-covered FCL runtime components packaged into its APK. Third-party
components retain their original licenses. See `android/launcher/LICENSE`,
`android/launcher/SOURCE_OFFER.md`, and [`LICENSING.md`](LICENSING.md) for the exact path scopes and
distribution details. The root `LICENSE` remains the unmodified Apache-2.0 license text.

## Example Mod
The `official-mods/example-mod` subproject is a small test mod for the named development pipeline. It imports mapped game classes such as `rustedwarfare.core.GameEngine`, logs Fabric `main` and `client` entrypoints, and logs the Rusted-specific `classpath_ready` and `before_game` callbacks.

Build the named development jar:

```bat
gradlew.bat :official-mods:example-mod:build
```

This creates:

```text
official-mods/example-mod/build/libs/rusted-fabric-example-mod-0.1.0.jar
```

Use that jar in a named development launch with `-Drusted.devNamed=true` and `game-lib-named.jar`.

Build the official-runtime jar:

```bat
gradlew.bat :official-mods:example-mod:remapJarToOfficial
```

This creates:

```text
official-mods/example-mod/build/libs/rusted-fabric-example-mod-0.1.0-official.jar
```

Use the official jar with the normal `game-lib.jar` runtime.

## Java Mod Menu

The `java-mod-menu` subproject adds a localized Java Mods button below the game's built-in Mods button.
It opens a native scrolling page containing Fabric's loaded mod metadata. Build its official-runtime
Jar with `gradlew.bat :official-mods:java-mod-menu:remapJarToOfficial`; `installToGameDir` installs it
by default. Project-owned Fabric IDs use the underscore convention documented in
[`official-mods/README.md`](official-mods/README.md).

## Performance Profiler

The `performance-profiler` official client mod provides a passive in-game diagnostics panel.
Press F8 to toggle the panel or F9 to start/stop Java sampling, including from menus without a
background battle. It measures frame intervals, Slick update/render durations, game-loop time,
and best-effort UI-event-to-page/render-end latency. Render-end timing does not measure GPU
presentation or input-to-photon latency; API-owned custom buttons may bypass the native UI-event
hook. Heap use and GC totals remain available in the panel.
The HUD uses the world HUD drawing hook and may not be visible in menus without a background
battle; F9 sampling still works there and reports status to the log. Renderers that do not emit
Slick lifecycle callbacks retain game-loop metrics but have no samples for the new Slick metrics.

Reports and collapsed stacks are saved asynchronously under `.rusted-fabric/profiles/` in the
game directory; the game log prints sampling status and the saved path. The HUD does not handle
mouse clicks, so it cannot act on a click that the game also received. The Windows installer
offers this diagnostic mod as an opt-in component.

## Modding with Fabric
Rusted Fabric Loader uses the standard Fabric mod discovery process and adds a few conveniences for Rusted Warfare:

- **Mod search paths** – Mods are loaded from Fabric's defaults **plus** a `javamods` directory next to the game files. You can override the location with `-Drusted.javamodsDir=/path/to/dir` if you prefer a different folder layout. `-Drusted.gameDir=...` also controls where the loader looks for the game files themselves. Both values are resolved and registered as extra Fabric mod directories at startup.
- **Game entrypoint** – The loader launches `com.corrodinggames.rts.java.Main` in official mode or `rustedwarfare.client.RustedWarfareMain` in named development mode after running Fabric's `main` and `client` entrypoints, so traditional Fabric mods continue to work before the game starts.
- **Custom API hooks** – The bundled Rusted Fabric API exposes two additional entrypoints for mod authors:
  - `rusted_fabric_loader:classpath_ready` runs after the game classpath (game-lib.jar, libs/, filtered android.jar) is injected. Implement this with a `Consumer<Map<String, Object>>` (extend `RustedFabricAPIEntrypoint` for convenience) to inspect the provided context or register transformers.
  - `rusted_fabric_loader:before_game` runs immediately before the game main class is invoked. The same `Consumer<Map<String, Object>>` contract applies.

Each callback receives a `RustedFabricAPIContext` describing the game directory, launch arguments,
mapping profile, and advertised capabilities. Legacy Android context fields remain for source
compatibility, but the maintained runtime is Windows desktop.

### Java custom unit assets
`rusted-fabric-api` includes `io.github.endx.rustedfabricapi.api.asset.JavaUnitAssetLoader` for Java-authored custom units. It is intentionally namespace-neutral: public methods accept and return `Object`, while the implementation resolves named and official game classes reflectively. The helper covers the v0.22 asset contracts:

- Load native images and sounds through `CustomUnitLoader` helpers.
- Apply `CustomUnitMetadata.image` plus frame layout fields consistently.
- Generate team-color body, turret, and zoomed-out icon arrays through the native `createTeamColorImages` helper.
- Set shadow/build icon fields, create sound/effect lists, register metadata in `pendingCustomUnitTypes`, and validate the basic asset contract before native finalization.
