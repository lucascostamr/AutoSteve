FROM node:26-slim AS node

FROM eclipse-temurin:25-jdk
# Virtual display + software OpenGL, so client game tests run without touching the desktop.
RUN apt-get update && apt-get install -y --no-install-recommends \
      xvfb xauth libgl1 libgl1-mesa-dri libglx-mesa0 libegl1 libxcursor1 libxrandr2 libxi6 libxinerama1 libxxf86vm1 libasound2t64 libatomic1 git \
    && rm -rf /var/lib/apt/lists/*
COPY --from=node /usr/local/bin/node /usr/local/bin/node
COPY --from=node /usr/local/lib/node_modules /usr/local/lib/node_modules
RUN ln -s ../lib/node_modules/npm/bin/npm-cli.js /usr/local/bin/npm
ENV GRADLE_USER_HOME=/cache/gradle npm_config_cache=/cache/npm LIBGL_ALWAYS_SOFTWARE=1
RUN mkdir -m 700 /run/game
# SDL cannot find a GLX visual on Xvfb, EGL works.
ENV XDG_RUNTIME_DIR=/run/game SDL_VIDEO_FORCE_EGL=1
WORKDIR /work
