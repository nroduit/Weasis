#!/bin/bash
# Entry point of the weasis/server image: starts a virtual display, then Weasis on it, and stays
# until the application ends. The arguments are those of the Weasis launcher (a folder of images,
# a command such as '$dicom:get -l /data'), so 'docker run weasis/server /data' opens /data.
#
# Batch job: when the first argument is --script, the container runs that script and ends.
#   docker run --rm -v ./job:/job:ro -v ./study:/data:ro -v ./out:/home/weasis/out \
#       weasis/server --script /job/check.weasis --set data=/data --set out=/home/weasis/out
# What follows the file is given to script:run (--set, --keep-going, --step-timeout, --timeout,
# --report ...). The answer of the script, one JSON object per step then a summary, goes to the
# standard output, and the log of the application to the standard error. A JUnit report is
# written to /home/weasis/out/<script name>.xml unless --report names another file. The exit
# status is the one of the script (0 passed, 1 a step failed, 2 usage, 4 timeout), 3 when the
# application did not start, 143 when the container was stopped before the end.
#
# Warm start: the image is built with the AOT caches of the application and of weasis-cli
# (--train, run by the Dockerfile), which the JVM maps instead of loading and linking the classes
# again. A container uses them and never records one: where they are missing (an image built
# without them, a volume mounted over the home of the instance) the AOT cache is off.
#
# Variables:
#   WEASIS_SCREEN     size and depth of the screen, 1920x1080x24 by default. The main window opens
#                     inside it, so it bounds the size of the views and of their captures.
#   WEASIS_JAVA_OPTS  options of the application JVM, typically the policy of the instance, which
#                     a caller cannot change:
#                       -Dweasis.commands.policy.network.read=allow
#                     They are not given to weasis-cli.
#   WEASIS_ACCEPT_DISCLAIMER
#                     'true' accepts the disclaimer of the first start (Weasis is not a certified
#                     medical device) in the name of who runs the container; otherwise its text
#                     is written to the log at every first start.
#   WEASIS_ASSUME_YES 'true' runs the script of a batch job with -y: a question a step opens
#                     takes its default answer instead of failing the step.
#   WEASIS_START_TIMEOUT
#                     seconds a batch job waits for the application to answer, 120 by default.
#   DISPLAY           display number, :99 by default.
#
# The instance is driven with 'docker exec <container> weasis-cli <command>'; 'docker stop' asks it
# to quit.

set -u

# The AOT cache of the application is <cache>/aot/<entry>-<launcher set>-<stamp>.aot, the stamp
# being the modification time of the runtime in milliseconds, in hexadecimal (AotCache of the
# bootstrap). One for this runtime means the image was trained.
aot_dir="${XDG_CACHE_HOME:-$HOME/.cache}/weasis/aot"
aot_stamp="$(printf '%x' "$(date -r /opt/weasis/lib/runtime +%s%3N)")"
trained() {
  ls "$aot_dir"/*-"$aot_stamp".aot > /dev/null 2>&1
}

train=0
if [ "${1:-}" = "--train" ]; then
  train=1
  shift
fi

script=""
if [ "${1:-}" = "--script" ]; then
  if [ -z "${2:-}" ]; then
    echo "weasis-entrypoint: --script needs a file" >&2
    exit 2
  fi
  script="$2"
  shift 2
  if [ ! -r "$script" ]; then
    echo "weasis-entrypoint: cannot read the script $script (is its folder mounted?)" >&2
    exit 2
  fi
fi

display="${DISPLAY:-:99}"
number="${display#:}"
number="${number%%.*}"
export DISPLAY=":$number"
screen="${WEASIS_SCREEN:-1920x1080x24}"

# A lock left by a container that was killed would make Xvfb refuse the display.
rm -f "/tmp/.X${number}-lock" "/tmp/.X11-unix/X${number}"

Xvfb "$DISPLAY" -screen 0 "$screen" -nolisten tcp -noreset &
xvfb_pid=$!

for _ in $(seq 1 100); do
  [ -S "/tmp/.X11-unix/X${number}" ] && break
  if ! kill -0 "$xvfb_pid" 2> /dev/null; then
    echo "weasis-entrypoint: Xvfb did not start on $DISPLAY with screen $screen" >&2
    exit 1
  fi
  sleep 0.1
done
if [ ! -S "/tmp/.X11-unix/X${number}" ]; then
  echo "weasis-entrypoint: no display $DISPLAY after 10 s" >&2
  kill "$xvfb_pid" 2> /dev/null
  exit 1
fi

# Only the application gets the options: JAVA_TOOL_OPTIONS in the environment of the container
# would also reach every weasis-cli call, which prints a notice for it on its error stream.
# The native library of the look and feel needs GTK, which the image does not have: it only serves
# window decorations and the system file chooser.
# Nobody is at this screen (weasis.commands.unattended): the notices of the first start go to the
# log, a question that opens is declined and fails its command unless the command ran with -y, a
# message is acknowledged.
# A container never records an AOT cache: that happens when the instance ends and takes most of
# the 10 s 'docker stop' allows, for a cache the next container does not have. It uses the one
# the image was built with.
options="-Dflatlaf.useNativeLibrary=false -Dweasis.commands.unattended=true"
if [ "$train" = 0 ] && ! trained; then
  options="$options -Dweasis.aot.cache=false"
fi
if [ "${WEASIS_ACCEPT_DISCLAIMER:-}" = "true" ]; then
  options="$options -Dweasis.show.disclaimer=false"
fi
if [ "$train" = 1 ]; then
  JAVA_TOOL_OPTIONS="$options" Weasis >&2 &
elif [ -n "$script" ]; then
  # the arguments belong to the script; the standard output is kept for its answer
  JAVA_TOOL_OPTIONS="$options ${WEASIS_JAVA_OPTS:-}" Weasis >&2 &
else
  JAVA_TOOL_OPTIONS="$options ${WEASIS_JAVA_OPTS:-}" Weasis "$@" &
fi
weasis_pid=$!

# 'docker stop' sends TERM: ask the instance to quit, so that it saves its state and removes its
# session folder, and let the wait below collect its status.
stopping=0
quit() {
  [ "$stopping" = 1 ] && return
  stopping=1
  echo "weasis-entrypoint: stopping" >&2
  weasis-cli -y weasis:quit > /dev/null 2>&1 || kill -TERM "$weasis_pid" 2> /dev/null
}
trap quit TERM INT

# Waits until the instance answers; 3 when it does not.
ready() {
  local waited=0 limit="${WEASIS_START_TIMEOUT:-120}"
  until weasis-cli --timeout 5 weasis:info > /dev/null 2>&1; do
    if ! kill -0 "$weasis_pid" 2> /dev/null; then
      echo "weasis-entrypoint: the application ended before it answered" >&2
      return 3
    fi
    if [ "$waited" -ge "$limit" ]; then
      echo "weasis-entrypoint: the application did not answer after $limit s" >&2
      return 3
    fi
    sleep 1
    waited=$((waited + 1))
  done
}

# Asks the instance to quit and waits for it, at most the seconds given.
leave() {
  if [ "$stopping" = 0 ]; then
    stopping=1
    weasis-cli -y weasis:quit > /dev/null 2>&1 || kill -TERM "$weasis_pid" 2> /dev/null
  fi
  for _ in $(seq 1 $(($1 * 10))); do
    kill -0 "$weasis_pid" 2> /dev/null || break
    sleep 0.1
  done
  kill -KILL "$weasis_pid" 2> /dev/null
  wait "$weasis_pid" 2> /dev/null
}

# Records the AOT caches while the image is built: a start of the application, the commands a
# caller sends first, the windows it may open, then the end of the instance, when the JVM
# assembles the cache. weasis-cli records its own in a detached process after its first call.
# What the run left besides the caches is removed: a container starts as a first start.
train() {
  ready || return 3
  local command
  for command in "weasis:info" "help --json" "help --agent" "workspace:list" "dicom:list" \
    "ui:actions" "ui:dialogs" "events:recent" "view3d:info" \
    "ui:action --id menu/file/preferences" "ui:dialog --id 1 --close"; do
    # shellcheck disable=SC2086
    weasis-cli --timeout 60 $command > /dev/null 2>&1 \
      || echo "weasis-entrypoint: training command failed: $command" >&2
  done
  for _ in $(seq 1 120); do
    ls "$aot_dir"/cli/*.aot > /dev/null 2>&1 && break
    sleep 1
  done
  leave 180
  if ! trained; then
    echo "weasis-entrypoint: no AOT cache of the application in $aot_dir" >&2
    return 1
  fi
  ls "$aot_dir"/cli/*.aot > /dev/null 2>&1 \
    || echo "weasis-entrypoint: no AOT cache of weasis-cli, its calls start cold" >&2
  find "$aot_dir" -type f ! -name '*.aot' -delete
  find "${XDG_CACHE_HOME:-$HOME/.cache}/weasis" -mindepth 1 -maxdepth 1 ! -name aot \
    -exec rm -rf {} +
  rm -rf "${XDG_CONFIG_HOME:-$HOME/.config}/weasis" "${XDG_DATA_HOME:-$HOME/.local/share}/weasis" \
    "${XDG_STATE_HOME:-$HOME/.local/state}/weasis" "$HOME/.java" "$HOME/.weasis" \
    "${XDG_CACHE_HOME:-$HOME/.cache}/mesa_shader_cache"
  du -sh "$aot_dir" >&2
}

# Runs the script of a batch job against the instance and gives its exit status.
batch() {
  ready || return 3

  # The client waits as long as the run may take: the limit of the run when --timeout gives one,
  # a day otherwise (the client has no 'wait forever').
  local report="" timeout=0 previous=""
  for arg in "$@"; do
    case "$arg" in
      --report=*) report="${arg#--report=}" ;;
      --timeout=*) timeout="${arg#--timeout=}" ;;
    esac
    case "$previous" in
      --report) report="$arg" ;;
      --timeout) timeout="$arg" ;;
    esac
    previous="$arg"
  done
  case "$timeout" in
    '' | *[!0-9]*) timeout=0 ;;
  esac
  local client=86400
  [ "$timeout" -gt 0 ] && client=$((timeout + 30))

  local name
  name="$(basename "$script")"
  if [ -z "$report" ] && [ -w /home/weasis/out ]; then
    # The report of an earlier run of the job is replaced: the instance refuses to overwrite a
    # file its session did not write. A report the caller names with --report is left to that rule.
    rm -f "/home/weasis/out/${name%.*}.xml"
    set -- "$@" --report "/home/weasis/out/${name%.*}.xml"
  fi
  local yes=()
  [ "${WEASIS_ASSUME_YES:-}" = "true" ] && yes=(-y)
  # in the background, so that 'docker stop' is handled while the script runs
  weasis-cli "${yes[@]}" --timeout "$client" script:run --file "$script" "$@" &
  local cli_pid=$! result=0
  while kill -0 "$cli_pid" 2> /dev/null; do
    wait "$cli_pid"
    result=$?
    [ "$stopping" = 1 ] && return 143
  done
  return "$result"
}

status=0
if [ "$train" = 1 ]; then
  train
  status=$?
  [ "$status" = 0 ] || leave 10
elif [ -n "$script" ]; then
  batch "$@"
  status=$?
  leave 10
else
  # wait returns when a trapped signal arrives: wait again until the process is gone.
  while kill -0 "$weasis_pid" 2> /dev/null; do
    wait "$weasis_pid"
    status=$?
  done
  [ "$stopping" = 1 ] && status=0
fi

kill "$xvfb_pid" 2> /dev/null
wait "$xvfb_pid" 2> /dev/null
exit "$status"
