# syntax=docker/dockerfile:1
# Release tags and multi-platform manifest digests are maintainer-owned metadata.
FROM amazoncorretto:25.0.5-al2023@sha256:288b5647146a21027688b52cc23d802ee6badb6f28632111b606b79262d9fc5f AS build
WORKDIR /build
COPY build.sbt ./
COPY project/build.properties project/plugins.sbt ./project/

# Keep the launcher download independent of application-source changes.
RUN set -eu; \
    version=$(sed -n 's/^sbt.version[[:space:]]*=[[:space:]]*\([^[:space:]]*\)[[:space:]]*$/\1/p' project/build.properties); \
    test "$version" = 1.10.7; \
    curl --fail --silent --show-error --location \
      "https://repo.maven.apache.org/maven2/org/scala-sbt/sbt-launch/$version/sbt-launch-$version.jar" \
      --output /opt/sbt-launch.jar; \
    printf '%s  %s\n' 3cca02818047327a83efde776103a1ef92f76f72c062badbbb062499a3270c07 /opt/sbt-launch.jar | sha256sum --check --status

COPY core/ ./core/
COPY core-rdf/ ./core-rdf/
COPY core-models/ ./core-models/
COPY core-pekko/ ./core-pekko/
COPY core-http/ ./core-http/
COPY core-proto/ ./core-proto/
COPY core-node/ ./core-node/
COPY core-email/ ./core-email/
COPY core-files/ ./core-files/
COPY core-sql/ ./core-sql/
COPY data/ ./data/
COPY user/ ./user/
COPY sla/ ./sla/
COPY api/ ./api/

# Pack production classes/resources only. No Test task or deployment script runs.
RUN --mount=type=cache,target=/root/.sbt \
    --mount=type=cache,target=/root/.ivy2 \
    --mount=type=cache,target=/root/.cache/coursier \
    java -Dsbt.supershell=false -Dsbt.log.noformat=true -Dsbt.server.autostart=false \
      -jar /opt/sbt-launch.jar 'project api' pack && \
    mkdir -p /out/lib && \
    cp api/target/pack/lib/*.jar /out/lib/ && \
    set -- /out/lib/cm-api_*.jar && \
    test "$#" -eq 1 && test -f "$1" && mv "$1" /out/api.jar

FROM eclipse-temurin:25.0.5.1_2-jre-jammy@sha256:1c6798886da1ae157e6c751cedb80eacf15d883e651ffe9acdcc534c19f482de AS runtime
LABEL org.opencontainers.image.title="Twill Community Backend"
WORKDIR /root
COPY --from=build /out/ /root/app/
COPY start.sh healthcheck community.conf version.txt /opt/twill/
COPY hostnames subscriptions.json elastic-search-setting-data-common.json elastic-search-setting-embeddings.json elastic-search-setting-user.json /root/
COPY email-templates/ /root/email-templates/
RUN chmod 755 /opt/twill/start.sh /opt/twill/healthcheck && \
    mkdir -p /root/storage && \
    command -v bash && command -v timeout && command -v awk

ENV LOG_LEVEL=INFO JVM_OPS="" BACKEND_HEAP_MB=768 BACKEND_MEMORY_LIMIT_MB=1024
EXPOSE 8801 8802 9902 9903
ENTRYPOINT ["/opt/twill/start.sh"]
CMD []
