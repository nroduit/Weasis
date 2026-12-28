# Weasis on a virtual display, driven by the commands: the desktop application in a container, for
# tests, batch jobs and the evaluation of agents. It is not a server product: one container runs
# one instance, which is one session, and nothing listens outside the container.
#
# Built from the content of weasis-native.zip, with the builder image of ../Dockerfile:
#   unzip weasis-native.zip -d weasis-native && cd weasis-native
#   docker buildx build --load -t weasis/builder:latest build/docker
#   docker buildx build --load -t weasis/server:latest -f build/docker/server/Dockerfile .
#
# Run, with the images to read under /data and the files to keep under the home of the instance:
#   docker run -d --name weasis -e WEASIS_ACCEPT_DISCLAIMER=true \
#     -v /path/to/dicom:/data:ro -v "$PWD/out:/home/weasis/out" weasis/server
#   docker exec weasis weasis-cli dicom:load --wait --path /data
#   docker exec weasis weasis-cli view2d:capture --out /home/weasis/out/view.png
#   docker stop weasis
# The image holds the AOT caches of the application and of weasis-cli, recorded by its last build
# step, so a container starts faster; '--build-arg WEASIS_WARM=false' builds it without them.
# Or as a batch job, which runs one script and ends with its status (see entrypoint.sh):
#   docker run --rm -v "$PWD/job:/job:ro" -v "$PWD/out:/home/weasis/out" weasis/server \
#     --script /job/check.weasis --set out=/home/weasis/out
# The instance runs as the user 'weasis' (1000:1000 unless WEASIS_UID and WEASIS_GID are given at
# build time): it must be able to read /data and to write the output folder.
# With a GPU ('--gpus all' and the NVIDIA container runtime) the 3D viewer is available; without
# one everything else works. Site certificates: mount a Java trust store on
# /etc/ssl/certs/java/cacerts, otherwise the instance trusts the authorities of its runtime.
# See entrypoint.sh for the variables, and docs/Native-Build-Overview.md for the rest.

ARG BUILDER=weasis/builder:latest

# Stage 1: the jpackage application image (launchers, runtime, launcher set), no installer.
FROM ${BUILDER} AS build
COPY . /work/weasis-native
RUN set -eux; \
    /work/weasis-native/build/script/package-weasis.sh --no-installer --jdk "$JAVA_HOME" \
      --input /work/weasis-native/bin-dist --output /work/out --temp /work/tmp; \
    test -x /work/out/Weasis/bin/Weasis; \
    test -x /work/out/Weasis/bin/weasis-cli

# Stage 2: the application, a virtual display, fonts and the EGL libraries of the 3D viewer.
FROM ubuntu:26.04

ENV LANG='C.UTF-8' LC_ALL='C.UTF-8'

# xvfb: the display. fontconfig and the fonts: annotations and labels draw text; fonts-noto-cjk
# covers Chinese, Japanese and Korean patient names. libegl1, libgl1 and the Mesa drivers: the 3D
# viewer creates its context on an EGL device, the GPU of the host when the container gets one
# (the vendor library then comes from the container runtime). Without a GPU the device is the
# software rasterizer, which the 3D viewer refuses: 'view3d:info' answers that 3D is unavailable.
# The X libraries are those the AWT toolkit of the runtime loads. tini reaps and forwards signals.
ARG FONT_PACKAGES="fonts-dejavu-core fonts-noto-cjk"
# The user of the instance. Give the owner of the mounted folders when it is not 1000:
#   --build-arg WEASIS_UID=$(id -u) --build-arg WEASIS_GID=$(id -g)
ARG WEASIS_UID=1000
ARG WEASIS_GID=1000
RUN set -eux; \
    apt-get update || (sleep 10 && apt-get update); \
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      xvfb tini ca-certificates fontconfig ${FONT_PACKAGES} \
      libegl1 libgl1 libgles2 libgl1-mesa-dri libegl-mesa0 libgbm1 \
      libx11-6 libxext6 libxrender1 libxtst6 libxi6 libxrandr2 libxcursor1 libxinerama1 libfreetype6 \
    ; \
    rm -rf /var/lib/apt/lists/*; \
    if id -u ubuntu > /dev/null 2>&1; then userdel -r ubuntu; fi; \
    groupadd --gid "${WEASIS_GID}" weasis; \
    useradd --create-home --uid "${WEASIS_UID}" --gid "${WEASIS_GID}" --shell /bin/bash weasis; \
    mkdir -p /data /home/weasis/out /tmp/.X11-unix; \
    chmod 1777 /tmp/.X11-unix; \
    chown weasis:weasis /home/weasis/out

COPY --from=build /work/out/Weasis /opt/weasis
COPY build/docker/server/entrypoint.sh /usr/local/bin/weasis-entrypoint
# The AOT cache is keyed by the modification time of the runtime, in milliseconds, and a layer
# archive keeps seconds: without a whole second here, an image that went through a registry would
# not find the cache it was built with.
RUN chmod 755 /usr/local/bin/weasis-entrypoint; \
    touch -d "@$(date +%s)" /opt/weasis/lib/runtime

ENV PATH=/opt/weasis/bin:$PATH \
    DISPLAY=:99 \
    WEASIS_SCREEN=1920x1080x24 \
    WEASIS_JAVA_OPTS="" \
    WEASIS_ACCEPT_DISCLAIMER="" \
    NVIDIA_VISIBLE_DEVICES=all \
    NVIDIA_DRIVER_CAPABILITIES=graphics,compute,utility

USER weasis
WORKDIR /home/weasis

# Warm start: one run of the application on the virtual display records the AOT caches of the
# application and of weasis-cli (about 100 MB), which every container then uses. They hold what
# the JVM computed from the classes of the image, nothing of a study or of a user.
# '--build-arg WEASIS_WARM=false' leaves them out.
ARG WEASIS_WARM=true
RUN if [ "${WEASIS_WARM}" = "true" ]; then weasis-entrypoint --train; fi

# The client starts a small JVM: keep the interval long.
HEALTHCHECK --interval=30s --timeout=15s --start-period=90s --retries=3 \
  CMD weasis-cli weasis:info > /dev/null 2>&1 || exit 1

ENTRYPOINT ["tini", "--", "weasis-entrypoint"]
