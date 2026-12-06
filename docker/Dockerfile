# Build stage: Bun (frontend), Maven and GraalVM (native executable). None of it ends up in the final image.
ARG BUN_VERSION=1.4.5
FROM oven/bun:${BUN_VERSION} AS bun

FROM ghcr.io/graalvm/native-image-community:25 AS build
ARG MAVEN_VERSION=3.9.11
RUN (microdnf install -y tar gzip findutils unzip || true) \
    && curl -fsSL "https://archive.apache.org/dist/maven/maven-3/${MAVEN_VERSION}/binaries/apache-maven-${MAVEN_VERSION}-bin.tar.gz" \
        | tar -xz -C /opt \
    && ln -s "/opt/apache-maven-${MAVEN_VERSION}/bin/mvn" /usr/local/bin/mvn
COPY --from=bun /usr/local/bin/bun /usr/local/bin/bun
WORKDIR /build
COPY pom.xml ./
COPY frontend ./frontend
COPY src ./src

# Tests run in CI, not in the image build. No BuildKit-only options here, so the classic Docker builder works too.
RUN mvn -B -Pnative -DskipTests package native:compile

# Runtime stage: the executable needs only glibc and zlib. Runs as a non-root user.
FROM debian:bookworm-slim
RUN useradd --system --uid 10001 --user-group --no-create-home meshary \
    && mkdir /data /files /backups \
    && chown meshary:meshary /data /files /backups
COPY --from=build --chown=meshary:meshary /build/target/Meshary /app/meshary
# The license of Meshary and of the components inside the executable.
COPY LICENSE /licenses/LICENSE
COPY licenses/THIRD_PARTY.md /licenses/THIRD_PARTY.md
COPY licenses /licenses/third-party
ENV MESHARY_DATA_DIR=/data \
    MESHARY_FILES_DIR=/files \
    MESHARY_BACKUP_DIR=/backups
VOLUME ["/data", "/files"]
EXPOSE 8080
USER meshary
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080 && printf "GET /actuator/health HTTP/1.0\r\nHost: localhost\r\n\r\n" >&3 && grep -q "\"UP\"" <&3'
ENTRYPOINT ["/app/meshary"]
