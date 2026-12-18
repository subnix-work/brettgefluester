# syntax=docker/dockerfile:1

# ---------- Build: compile Brettgeflüster with the public Tinox release ----------
FROM debian:trixie AS build

ARG TINOX_VERSION=2.9.11
ARG TINOX_SHA256=2a6ff44a60f5883a03b9dfb48e826fded993a5b6db549cb00e6ac434a02e4b4f

RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      ca-certificates curl llvm clang libc6-dev libgc-dev zlib1g-dev libssl-dev libpq-dev \
 && rm -rf /var/lib/apt/lists/*

# Tarball layout: tinox-X/{tinox,runtime.c,runtime.h,core/core/<module>}
# Expected install layout: /usr/local/bin/tinox, /usr/share/tinox/{runtime.c,runtime.h,core/tinox/core/<module>}
RUN curl -fsSL -o /tmp/tinox.tar.gz \
      "https://github.com/subnix-work/tinox/releases/download/v${TINOX_VERSION}/tinox-${TINOX_VERSION}-linux-x86_64.tar.gz" \
 && echo "${TINOX_SHA256}  /tmp/tinox.tar.gz" | sha256sum -c - \
 && mkdir -p /tmp/tinox /usr/share/tinox/core/tinox \
 && tar xzf /tmp/tinox.tar.gz -C /tmp/tinox --strip-components=1 \
 && install -m 0755 /tmp/tinox/tinox /usr/local/bin/tinox \
 && cp /tmp/tinox/runtime.c /tmp/tinox/runtime.h /usr/share/tinox/ \
 && cp -r /tmp/tinox/core/core /usr/share/tinox/core/tinox/core \
 && rm -rf /tmp/tinox /tmp/tinox.tar.gz \
 && tinox --version

WORKDIR /src
COPY tinox.toml tinox.lock ./
COPY migrations ./migrations
COPY src ./src
RUN tinox install && tinox build

# ---------- Runtime: only the binary, the static files and the shared libraries ----------
FROM debian:trixie-slim

RUN apt-get update \
 && apt-get install -y --no-install-recommends libgc1 zlib1g libssl3t64 libpq5 ca-certificates \
 && rm -rf /var/lib/apt/lists/* \
 && useradd --system --uid 10001 --home-dir /app --shell /usr/sbin/nologin brett

WORKDIR /app
COPY --from=build /src/brettgefluester /app/brettgefluester
COPY static /app/static

ENV BG_STATIC_DIR=/app/static
USER brett
EXPOSE 8080 8088

# /health checks the database connection too; plain bash, no curl in the image.
HEALTHCHECK --interval=15s --timeout=5s --start-period=20s --retries=4 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080 && printf "GET /health HTTP/1.0\r\nHost: localhost\r\n\r\n" >&3 && grep -q "\"database\":\"ok\"" <&3'

ENTRYPOINT ["/app/brettgefluester"]
