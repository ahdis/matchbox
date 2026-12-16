FROM eclipse-temurin:25-jre-alpine
EXPOSE 8080

# Apply the latest Alpine security patches to the base image
RUN apk upgrade --no-cache

COPY ./target/matchbox.jar /matchbox.jar

ENV LANG='en_US.UTF-8' LANGUAGE='en_US:en' LC_ALL='en_US.UTF-8'

# Create a new user and switch to it. UID and GID 1000 as in the earlier images, so that volumes keep working.
# The user can write to /database, /config, its home (packages, terminology cache) and /tmp only: / and
# /matchbox.jar stay root's.
RUN adduser -D -g '' -u 1000 matchbox
ENV HOME=/home/matchbox
RUN mkdir -p /database && chown matchbox:matchbox /database
RUN mkdir -p /config && chown matchbox:matchbox /config

# Numeric, so that Kubernetes can check runAsNonRoot
USER 1000:1000

ENV HEALTHCHECK_URL=http://localhost:8080/matchboxv3/actuator/health

# Alpine has no curl: BusyBox wget
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=3 \
  CMD wget -q --spider $HEALTHCHECK_URL || exit 1

# The heap is sized relative to the memory limit of the container (70%), see docs/reference/docker-image.md
ENV JDK_JAVA_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError -XX:+UseStringDeduplication"

ENTRYPOINT ["java", \
  "-Dfhir.settings.path=/config/fhir-settings.json", \
  "-Dspring.config.additional-location=optional:file:/config/application.yaml,optional:file:application.yaml", \
  "-jar", "/matchbox.jar"]

# used by .github/workflows/
