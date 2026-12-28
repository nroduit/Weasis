# Native installer build — overview & constraints

How the platform installers are produced by `.github/workflows/build-installer.yml`, and the binary-compatibility constraints that contributors must respect when changing the packaging.

> TL;DR — `jpackage` only *assembles and packages* prebuilt binaries (Temurin JDK, OpenCV);
> it never compiles against the build host's libc. The **glibc floor of the Linux packages is
> `GLIBC_2.27`** on x86-64 and aarch64, fixed by the bundled natives, **independent of the build OS**.

## 1. Build jobs

The workflow is triggered manually (`workflow_dispatch`).
Its `platforms` input selects `all`, `none` (only the shared payload) or a comma-separated subset of `windows-x86-64`, `macosx-x86-64`, `macosx-aarch64`, `linux-x86-64`, `linux-aarch64`.

| Job | Runs on | Produces |
|-----|---------|----------|
| `setup` | `ubuntu-latest` | the `jpackage` and Linux build matrices, from the `platforms` input |
| `build` | `ubuntu-latest` | `weasis-native.zip`, the shared payload (Maven build, JDK 27 Temurin) |
| `jpackage` | macOS and Windows runners | `.pkg` (macOS x86-64 and aarch64), `.msi` (Windows x86-64) |
| `linux-multiarch` | `ubuntu-latest` + Docker (Buildx, QEMU) | `.deb` and `.rpm` for x86-64 and aarch64 |

Every installer is published as a workflow artifact with a `.sha256` file.

```
setup ─┐
build ─┴─► weasis-native.zip ─┬─► jpackage (macOS, Windows)  ─► .pkg / .msi
                              └─► linux-multiarch (Docker)   ─► .deb / .rpm
```

Linux is built **only** in the Docker job, which runs `weasis-distributions/script/package-weasis.sh` inside the `weasis/builder` image (`weasis-distributions/docker/Dockerfile`).
Docker provides the aarch64 build (through QEMU) and a pinned toolchain (JDK, `rpmbuild`, `fakeroot`); it is **not** used to control glibc compatibility.

## 2. Binary compatibility

### Linux: glibc floor

`jpackage` does not compile or link anything against the host libc: it copies the JDK launcher and runtime and the third-party native libraries, then calls `dpkg-deb` / `rpmbuild`.
The glibc required at run time is therefore the highest symbol version referenced by those prebuilt binaries: OpenCV (`2.27`, with the C++ runtime linked in statically), the JDK launcher and runtime (`2.14`–`2.17`).
The 3D viewer adds no native library of its own: it calls the system OpenGL, EGL, WGL or CGL libraries through the Foreign Function & Memory API.

`GLIBC_2.27` (February 2018) covers Ubuntu 18.04, Debian 10, RHEL 8 and later.

The floor is also the configuration value `weasis.native.glibc.min` of `base.json` (both copies), kept with the native library versions: the launcher checks it at start, before any native library loads (`GlibcFloor`, reading `gnu_get_libc_version()` through the FFM API), and a Linux below it, or without glibc, is told that the system is not supported and stops with exit code 79, which the bootstrap neither retries nor comments.
Bump the value with the OpenCV artifact when its highest `GLIBC_` symbol moves; the pre-tag checks of the release compare it with the floor stated here.

Rules:

- Do not add a native binary compiled on the build host: it would raise the floor to the host glibc.
- Changing the Docker base image has **no effect** on the floor; lowering the floor requires rebuilding OpenCV with an older toolchain.
- The `.deb` declares `libstdc++6, libgcc1`; the `.rpm` declares none and lets `rpmbuild` derive `Requires` from the actual ELF symbol versions.

Check the floor of a native library with:

```bash
objdump -T <file>.so | grep -oE 'GLIBC_[0-9]+\.[0-9]+' | sort -V | tail -1
```

### macOS and Windows

The same principle applies: the installers bundle the prebuilt Temurin runtime and native libraries, so their supported OS versions follow those binaries, not the runner image.

## 3. Packaging constraints

| Platform | Constraint |
|----------|------------|
| **All** | JDK 27 Temurin (`JDK_VERSION` in the workflow), except the macOS x64 installer on JDK 26 (Temurin 27 has no macOS x64 build, so that platform runs without the AOT class-linking tier); the `--add-modules` list is OS-specific (Windows adds `jdk.crypto.mscapi`). JDK 27 is required for the AOT class-linking tier of the application and `weasis-cli` caches (JDK-8373392) |
| **Linux** | `.deb`/`.rpm` are built in a **single** jpackage step from `--input`. The two-step path (`--app-image` then `--type deb`) loses the launcher icons on JDK 26+ |
| **Linux/Docker** | `JAVA_TOOL_OPTIONS=-Djdk.lang.Process.launchMechanism=vfork`: the default process spawn mechanism is unreliable under QEMU |
| **macOS** | Native libraries inside JARs are signed (`--options runtime --timestamp`) before jpackage repacks them; `--mac-sign` is used at the app-image stage only, **never** at the `pkg` stage, which would break notarization |
| **Windows** | WiX 4+ is required by jpackage on JDK 26+; per-architecture `--win-upgrade-uuid`; the MSI is built from the app-image |

`weasis-distributions/script/launch-options.sh` is the single source of truth for the JDK modules and the `--java-options` of the native launchers.
The workflow (macOS, Windows) and `package-weasis.sh` (Linux) both source it with the platform as argument, so the launchers cannot drift apart.
The module list is read from `build.properties` (`jdk.modules`, filtered from the pom), the same value the package declares in `weasis.requires.modules`.

The native launchers start the **bootstrap** (`weasis-bootstrap.jar`, stage 1), so their options are those of a small, short-lived JVM; the options of the application (stage 2) are served by the package (`weasis.launcher.jvm-options` in `base.json`, also from the pom) and applied by the bootstrap.
macOS is the exception: LaunchServices delivers the open-file and `weasis://` events to the process it started, and AppKit hands them only to the bundle's own launcher, so the bootstrap runs the launcher set in that process and its `.cfg` carries the application options.
There the launcher set keeps its plain `.jar` names, so jpackage puts it on the class path of the launchers and the system class loader runs it (a set from the hub still runs in a child class loader).
For the per-user AOT cache, which a read-only `.cfg` cannot name, the bootstrap replaces itself once (`execv`, same executable and PID) with the AOT flags in `JAVA_TOOL_OPTIONS`; a marker file it writes before, deleted at READY, lets the next start discard a cache that never reached READY, since no stage 1 is left to watch.
The macOS launchers show no splash in stage 1 (AppKit must stay untouched before the replacement), and `weasis-cli` runs without an AOT cache there, as the second JVM start would cost more than the cache saves.
The **Dicomizer** and **weasis-cli** launchers do not inherit the command-line options: jpackage discards them for a launcher whose properties file sets `java-options`, so `resources/<platform>/*-launcher.properties` repeat the stage-1 set and name the entry class (`weasis.bootstrap.entry`).
See `weasis-launcher/docs/Launcher-Overview.md` (“Bootstrap and Launcher Set”) for the runtime side.

## 4. The launcher set in the package and in the image

The distribution build copies the launcher jar and the common libraries, plain, into `bin-dist/weasis/launcher/` next to their `launcher.sha256` manifest (written by `org.weasis.bootstrap.tool.Sha256Sum`), and declares them in `base.json` (`weasis.launcher.url`, `.libs`, `.sha256`).
The same libraries stay in `bundle/` as `.jar.xz` for the development launch and remote codebases.
A hub serves `launcher/` like the bundles.

Before jpackage runs, the packaging step renames `launcher/*.jar` to `*.jar.embedded` on Linux and Windows: jpackage adds every plain `*.jar` found under `--input` to the class path of the native launchers, which must carry `weasis-bootstrap.jar` only.
The bootstrap builds the class path of stage 2 itself, from the embedded set or from a set downloaded into the per-user cache.
On macOS the set keeps its plain names and is on the class path of the launchers, which run it (see §3).
Any other plain jar under `--input` fails the build, so **`-P compressXZ` is required** when building `weasis-distributions` for native packaging (CI always uses it).
A site that signs its own launcher sets drops the certificates in `launcher/truststore/` through `prepare-input-site.sh`.

## 5. Deployment-specific customization

Both build paths look for two optional scripts next to `package-weasis.sh`.
They are not part of the public distribution; when absent, the stock installers are built.

| Script | Called | Purpose |
|--------|--------|---------|
| `script/launch-options-site.sh` | sourced last by `launch-options.sh` | appends to the common launch options (e.g. a configuration service URL) |
| `script/prepare-input-site.sh` | before jpackage, with `bin-dist/weasis` as argument | adapts the packaged payload |

`weasis-native.zip` is uploaded by the `build` job before any packaging, so `prepare-input-site.sh` never modifies the published server payload.

## 6. Pre-release builds

A version with a suffix in the pom (`<changelist>-beta.1</changelist>`, so `5.0.0-beta.1`; a
`-SNAPSHOT` counts too) is a **pre-release**. Both build paths read the suffix from the version
and apply the same rules. A preview has the identity of a release (application name, package name,
MSI upgrade code, bundle identifier): its installer replaces an installed 4.x release, and it is
itself replaced by the next preview and by the 5.0.0 release on every platform:

| Rule | Why |
|------|-----|
| jpackage gets the **clean** version `5.0.0` (`--app-version`) | the MSI `ProductVersion` and `CFBundleShortVersionString` accept `x.y.z` only |
| the installer **files** carry the full version: `Weasis-5.0.0-beta.1-x86-64.msi`, `Weasis-5.0.0-beta.1-aarch64.pkg` | a tester sees which beta is installed from the file; a release and its betas never share a file name |
| the Linux packages take the **release** `0.<suffix>`: `weasis_5.0.0-0.beta.1_amd64.deb`, `weasis-5.0.0-0.beta.1.x86_64.rpm` (a release has `1`) | `dpkg` and `rpm` sort `5.0.0-0.beta.1 < 5.0.0-0.beta.2 < 5.0.0-1`, so the release upgrades the preview |
| the MSI upgrade range includes the **same version** (`IncludeMaximum="yes"` in `main.wxs`) | the betas and the release share `ProductVersion` 5.0.0; without it the release would install beside the beta |
| the installers **register the `weasis://` scheme and `weasis-cli`** as a release does (`CFBundleURLTypes` and the `postinstall` script on macOS, the `.desktop` MIME type on Linux, the `URIHandlerRegistry` component of the MSI) | a viewer hub or browser link opens the installed Weasis, preview or release, and the scripted tests reach it through `weasis-cli` |
| the application itself reads the suffix (`Prerelease` in the launcher): *preview, not ready for production* in the title and the About box, a notice at start, `weasis:info` reports `prerelease` | the user knows what runs; the one-time migration of `~/.weasis` stays off |

The GitHub release of a tag with a suffix is a pre-release whose body is `docs/release-notes/<tag>.md`
(the Changelog workflow); the changelog of the issues is generated at the release only.

## 7. The jpackage runtime and the AOT cache

- `--jlink-options "--strip-debug --no-man-pages --no-header-files --generate-cds-archive"` replaces jpackage's defaults **on purpose**: the default set includes `--strip-native-commands`, but `bin/java` must remain because the bootstrap spawns `<runtime>/bin/java` for stage 2 and the AOT assembly phase (`-XX:AOTCacheOutput`) spawns it at JVM exit.
- `--generate-cds-archive` ships a base CDS archive (`lib/server/classes.jsa`) that speeds up the stage-1 bootstrap JVM where it has no AOT cache of its own, and the first (untrained) launch of stage 2.
- On Windows the app image carries the AOT cache of stage 1 (`app/bootstrap.aot`), which the main launcher names (`-XX:AOTCache`).
  `createStage1AotCache` of `launch-options.sh` records it after the app-image step, with the runtime of the image and the stage-1 options: the bootstrap goes through a normal start with a JVM printing its version in place of stage 2 (`weasis.bootstrap.stage1.record`).
  The JVM refuses `-Xshare` together with an AOT cache, so the stage-1 options leave it to its default.
  The cache keeps working when the image is installed elsewhere, as long as `weasis-bootstrap.jar` keeps its time stamp; a changed jar or a missing file leaves the JVM without it.
  The Linux deb and rpm are built in one jpackage step, with no image to record it into, so they carry no stage-1 cache.

## 8. Files

| File | Role |
|------|------|
| `.github/workflows/build-installer.yml` | CI pipeline |
| `weasis-distributions/script/package-weasis.sh` | jpackage build for one platform (Linux in CI, any platform locally) |
| `weasis-distributions/script/launch-options.sh` | JDK modules and the options of the stage-1 launchers |
| `weasis-distributions/script/build.properties` | versions, `jdk.modules` and `bootstrap.protocol`, filtered from the pom |
| `weasis-distributions/docker/Dockerfile` | `weasis/builder` image for the Linux packages |
| `weasis-distributions/docker/server/` | `weasis/server` image: the application on a virtual display, driven by `weasis-cli` (§9) |
| `weasis-distributions/script/resources/<platform>/` | icons, installer resources, Dicomizer and weasis-cli launcher properties |

## 9. Container image on a virtual display

`docker/server/` builds `weasis/server`: the desktop application on a virtual display (Xvfb) in a
container, driven only by `weasis-cli`, for tests, batch jobs and the evaluation of agents.
It is not a server product: a container runs one instance, which is one session, and nothing
listens outside it.

The image is built from the content of `weasis-native.zip`, in two stages: the builder image of
`docker/Dockerfile` runs `package-weasis.sh --no-installer`, then the application image is copied
onto Ubuntu with Xvfb, fonts and the EGL libraries.

```bash
unzip weasis-native.zip -d weasis-native && cd weasis-native
docker buildx build --load -t weasis/builder:latest build/docker
docker buildx build --load -t weasis/server:latest -f build/docker/server/Dockerfile .
```

```bash
docker run -d --name weasis -e WEASIS_ACCEPT_DISCLAIMER=true \
  -v /path/to/dicom:/data:ro -v "$PWD/out:/home/weasis/out" weasis/server
docker exec weasis weasis-cli dicom:load --wait --path /data
docker exec weasis weasis-cli view2d:capture --out /home/weasis/out/view.png
docker stop weasis
```

**Batch job.** With `--script` as first argument the container runs one script and ends; what
follows the file is given to `script:run` (`--set`, `--keep-going`, `--step-timeout`, `--timeout`,
`--report`):

```bash
docker run --rm -e WEASIS_ACCEPT_DISCLAIMER=true \
  -v "$PWD/job:/job:ro" -v /path/to/dicom:/data:ro -v "$PWD/out:/home/weasis/out" \
  weasis/server --script /job/check.weasis --set data=/data --set out=/home/weasis/out \
  > steps.jsonl
```

The answer of the script (one JSON object per step, then a summary) goes to the standard output
and the log of the application to the standard error. A JUnit report is written to
`/home/weasis/out/<script name>.xml` when that folder is writable, replacing the one of an
earlier run, unless `--report` names another file. Any other file a step writes must not exist
yet: the instance does not overwrite a file its session did not write, so a job that is run
again needs an empty output folder or names that change. The exit status of the container is the one of the script: 0 passed, 1 a step
failed, 2 usage (a script that cannot be read included), 4 timeout; 3 when the application did
not answer within `WEASIS_START_TIMEOUT` seconds (120), 143 when the container was stopped before
the end. The instance is unattended, so a step that opens a question fails with `declined`;
`-e WEASIS_ASSUME_YES=true` runs the script with `-y`, which takes the default answers. See
`docs/testing-with-commands.md` for the script language.

| Topic | Rule |
|-------|------|
| **User** | the instance runs as `weasis`, 1000:1000 unless `--build-arg WEASIS_UID=… --build-arg WEASIS_GID=…`; it must be able to read the mounted input and to write the output folder |
| **Files** | the write policy of a remote caller applies: under the home of the instance, the temporary directory and the session folder, so the output folder is mounted under `/home/weasis` |
| **Policy** | closed by default (no network); what the image opens is given by `WEASIS_JAVA_OPTS` (`-Dweasis.commands.policy.network.read=allow`), never by the caller |
| **Screen** | `WEASIS_SCREEN` (`1920x1080x24`); it bounds the size of the views and of their captures |
| **Dialogs** | The entry point sets `-Dweasis.commands.unattended=true`: a question that opens is declined and its command fails (`declined`) unless the command ran with `-y`, which takes its default answer; a message is acknowledged with a notice. `ui:dialogs` and `ui:dialog` list, answer and close what is open (see *Dialogs without a person* in the launcher overview) |
| **First start** | Nothing is shown: the disclaimer and the notice of a pre-release build are written to the log. `WEASIS_ACCEPT_DISCLAIMER=true` accepts the disclaimer in the name of who runs the container and leaves it out of the log |
| **3D** | needs a GPU (`--gpus all` with the NVIDIA container runtime): the software rasterizer is refused and `view3d:info` then answers that 3D is unavailable |
| **GTK** | not in the image: the desktop integration of Java (`Desktop`) and the native library of the look and feel are off, which the launcher tolerates |
| **AOT cache** | recorded when the image is built, never by a container. The last step of the Dockerfile runs the application once on the virtual display (`weasis-entrypoint --train`: a start, the first commands of a caller, the preferences window, the end) and keeps the caches of the application and of `weasis-cli` under the home of the instance, about 100 MB; what else the run left is removed, so a container still starts as a first start. A container uses them: ready in 2.7 s instead of 3.5 s on a large machine, 8 s instead of 12 s on one CPU, 4 s instead of 6.4 s with 1 GB and two CPUs. Where they are missing (`--build-arg WEASIS_WARM=false`, a volume mounted over `/home/weasis`) the application runs with the AOT cache off, since recording one happens when the instance ends and takes most of the 10 s `docker stop` allows. The cache is keyed by the modification time of the runtime, which the Dockerfile sets to a whole second because a layer archive keeps no more |
| **Certificates** | a Java trust store mounted on `/etc/ssl/certs/java/cacerts` is merged; otherwise the authorities of the runtime are trusted |
| **Stop** | `docker stop` asks the instance to quit (`weasis:quit`), about one second |
| **Health** | `weasis-cli weasis:info` every 30 s |

## Integrity list and signature

The distribution build writes into `conf/base.json` an `integrity` object: the SHA-256 and size of
every jar of the bundle, of the translation packages (`bundle-i18n`) and of the launcher set
(`IntegrityTool digest`, the `config-integrity` step of `weasis-distributions/pom.xml`, after the
jars are signed and before `compressXZ` packs them), and `launcherManifest`, the SHA-256 of
`launcher.sha256`. The launcher checks every download and every cached jar against it; when the
list is signed, a jar it does not name is refused, at its download and when the cache is loaded
(plugins, libraries, translation packages), and stage 1 runs no launcher set whose manifest is not
the one the signed configuration names. A jar of the launcher set that shares its name with a
bundle jar is listed once, with the bundle digest: the launcher set is bound by its manifest. Given a release key (`-Dweasis.release.key=<file>`, the `sign-config`
profile; the installer workflow takes it from the `WEASIS_RELEASE_KEY` secret), the build also
writes `conf/base.json.sig`, an Ed25519 signature `<key id>:<base64>` the launcher verifies with
the public keys shipped in `release-keys.json`; `weasis:info --integrity` then answers `signed`,
`digest` without a signature. A site that serves its own `base.json` signs it the same way with
its own key, dropped as `<application folder>/launcher/integrity-keys/<id>.pub`, beside the
installed launcher; a launcher set served by Viewer Hub runs from a cache folder and reads the
keys there too. The configuration files are filtered by the build into `target/tmp/config` before
the digest, so the signature covers the bytes the package ships.

A signed remote configuration is refused when it may be a replay: its signature expired
(`integrity.expires`, written by Viewer Hub, which signs what it serves) or its package
(`weasis.version`) is older than `floor` in `release-keys.json` of the installed launcher, the
oldest version without a known security issue, raised by the release that fixes one. Stage 1 checks
the same before it runs the launcher set of a remote configuration, so that a genuine old launcher
set cannot be replayed to skip the checks; the extended configuration, unsigned, may not change the
keys a signed configuration vouches for (plugins, launcher, JVM and network properties).
