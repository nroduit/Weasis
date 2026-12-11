#!/bin/bash
# Single source of truth for the jpackage JDK modules and the launch options of stage 1, the
# bootstrap JVM of the native launchers. It is shared by package-weasis.sh (local builds and the
# Linux deb/rpm built in Docker) and by .github/workflows/build-installer.yml (macOS and Windows
# builds), so that every installer ships launchers with the same configuration.
#
# The options of the application process (stage 2) are not here: they are served by the package
# (weasis.launcher.jvm-options in base.json, filtered from the pom) and applied by the bootstrap.
# macOS replaces stage 1 by stage 2 in the same process (execv) instead of spawning it; its .cfg
# still carries the full set for the in-process fallback.
#
# Usage: . launch-options.sh <macosx|windows|linux>
# Defines: JDK_MODULES, customOptions[], commonOptions[]

launchOptionsDir=$(dirname "${BASH_SOURCE[0]}")

# The curated module list is a fact of the package (jdk.modules in the pom, filtered into
# build.properties and into weasis.requires.modules of base.json), so the installers and the
# package agree by construction. jdk.localedata => other locale data; jdk.jdwp.agent => debugging.
JDK_MODULES_BASE=$(grep -i "^jdk.modules=" "${launchOptionsDir}/build.properties" | sed 's/^.*=//')
if [ -z "$JDK_MODULES_BASE" ] ; then
  echo "ERROR: jdk.modules is not defined in ${launchOptionsDir}/build.properties" >&2
  exit 1
fi

# Stage 1 is a tiny JVM: it checks the single instance, resolves the launcher set and spawns
# stage 2 with the served options. Its splash is closed when stage 2 starts. The JVM refuses
# -Xshare (auto is the default) together with an AOT cache.
stage1JvmOptions=("-XX:+UseSerialGC" "-XX:TieredStopAtLevel=1" "-Xmx96m")
stage1Options=()
for option in "${stage1JvmOptions[@]}"; do
  stage1Options+=("--java-options" "$option")
done

case "$1" in
  macosx)
    JDK_MODULES="$JDK_MODULES_BASE"
    # No splash in stage 1: open-file events reach the process LaunchServices started, so the
    # bootstrap replaces itself (execv, same PID) by the stage-2 JVM before AppKit is initialized;
    # stage 2 shows the splash (weasis.launcher.jvm-options). The options below only serve the
    # fallback that runs stage 2 in this process (-Dweasis.bootstrap.inprocess=true, or a failed
    # execv): they must match weasis.launcher.jvm-options of the pom, except the accessibility
    # provider, since the system class loader holds weasis-bootstrap.jar only.
    customOptions=("--java-options" "-Dapple.laf.useScreenMenuBar=true" \
    "--java-options" "-Dapple.awt.application.appearance=NSAppearanceNameDarkAqua")
    commonOptions=("--java-options" "--enable-native-access=ALL-UNNAMED" \
    "--java-options" "-XX:MaxRAMPercentage=25" \
    "--java-options" "-XX:+UseStringDeduplication" \
    "--java-options" "-Djavax.accessibility.assistive_technologies=org.weasis.bootstrap.EmptyAccessibilityProvider" \
    "--java-options" "-Djavax.accessibility.screen_magnifier_present=false")
    ;;
  windows)
    JDK_MODULES="$JDK_MODULES_BASE,jdk.crypto.mscapi"
    customOptions=("--java-options" "-splash:\$APPDIR\resources\images\about-round.png")
    # The AOT cache of stage 1, recorded into the app image by createStage1AotCache. Not on Linux:
    # the deb and rpm are built in one jpackage step, with no image to record it into, and a JVM
    # whose cache file is missing prints errors on the terminal.
    commonOptions=("${stage1Options[@]}" "--java-options" "-XX:AOTCache=\$APPDIR\bootstrap.aot")
    ;;
  linux)
    JDK_MODULES="$JDK_MODULES_BASE"
    customOptions=("--java-options" "-splash:\$APPDIR/resources/images/about-round.png")
    commonOptions=("${stage1Options[@]}")
    ;;
  *)
    echo -e "ERROR: launch-options.sh expects a platform (macosx, windows or linux), got '$1'" >&2
    exit 1
    ;;
esac

# Records the AOT cache of stage 1 (Windows) into <app dir>/bootstrap.aot, with the runtime of the
# app image and the stage-1 options, as the cache only serves the JVM that recorded it. The
# bootstrap goes through a normal start, its folders in a temporary directory, with a JVM that
# prints its version in place of stage 2 (weasis.bootstrap.stage1.record). The cache keeps working
# when the image moves, as long as weasis-bootstrap.jar keeps its time stamp; otherwise the JVM
# starts without it.
# Usage: createStage1AotCache <app dir of the image> <bin/java of the image>
createStage1AotCache() {
  local appDir java=$2 jar aot tmpDir tmpArg status
  appDir=$(cd "$1" && pwd) || return 1
  jar="$appDir/weasis-bootstrap.jar"
  aot="$appDir/bootstrap.aot"
  # The cache holds the time stamp of the jar: a whole even second is kept by the 2-second time
  # stamps of the MSI cabinet.
  touch -d "@$(( $(date +%s) / 2 * 2 ))" "$jar" || return 1
  tmpDir=$(mktemp -d)
  tmpArg=$tmpDir
  if command -v cygpath > /dev/null ; then
    # Windows separators, as in the class path of the launcher: the JVM does not match a mixed
    # path once the image has moved
    jar=$(cygpath -w "$jar")
    aot=$(cygpath -w "$aot")
    tmpArg=$(cygpath -w "$tmpDir")
  fi
  "$java" "${stage1JvmOptions[@]}" "-XX:AOTCacheOutput=${aot}" -Djava.awt.headless=true \
    "-Dweasis.path=${tmpArg}" -Dweasis.bootstrap.stage1.record=true \
    -cp "$jar" org.weasis.bootstrap.Bootstrap
  status=$?
  rm -rf "$tmpDir"
  if [ $status -ne 0 ] || [ ! -s "$aot" ] ; then
    echo "ERROR: the AOT cache of stage 1 was not recorded into ${appDir}" >&2
    return 1
  fi
}

# Optional deployment options (configuration service URL, institutional defaults). The file is not
# part of the public distribution: when it is absent, only the options above are applied. A
# -Dweasis.* option given here reaches stage 2: the bootstrap forwards every weasis.* property.
if [[ -f "${launchOptionsDir}/launch-options-site.sh" ]] ; then
  source "${launchOptionsDir}/launch-options-site.sh"
fi
