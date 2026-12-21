# Docker image

matchbox-server is published as a Docker image. See [Run Matchbox with Docker](../how-to/run-with-docker.md) to use it.

## Image

| Property       | Value                                                                                   |
|----------------|-----------------------------------------------------------------------------------------|
| Image          | `ghcr.io/ahdis/matchbox`                                                                |
| Tags           | `vX.Y.Z` for each release (e.g. `v5.0.0`), `latest` for the latest release, not moved by a pre-release (e.g. `v5.1.0-rc1`) |
| Platforms      | `linux/amd64`, `linux/arm64`                                                            |
| Base image     | `eclipse-temurin:25-jre-alpine` (Alpine Linux, Java 25 JRE), from Matchbox 5.0.2 on     |
| Exposed port   | `8080`                                                                                  |
| User           | `matchbox`, UID and GID `1000` (not root), set as `USER 1000:1000`                      |
| Application    | `/matchbox.jar`                                                                         |

The images are published to the GitHub container registry from Matchbox 5.0.0 on. The earlier releases (before
5.0.0) are in the Google Artifact Registry, `europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox`, which doesn't get 
new releases.

The image contains no implementation guide besides the packages [bundled with Matchbox](matchbox-engine-api.md#bundled-packages).

## Operating system {: #operating-system}

The image is built on Alpine Linux and gets the latest Alpine package updates (`apk upgrade`) when it is built. For
an image built `FROM ghcr.io/ahdis/matchbox`:

- the package manager is `apk` (e.g. `RUN apk add --no-cache <package>`, as `root`: the image runs as `matchbox`), not
  `apt-get`
- the shell is BusyBox `sh`: there is no `bash`
- there is no `curl`: BusyBox `wget` is there (e.g. `wget -q -O - http://localhost:8080/matchboxv3/actuator/health`)
- the C library is musl, not glibc
- the image has a JRE, not a JDK: the JDK tools (`jcmd`, `jstack`, `jmap`, …) are not in the image

Up to Matchbox 5.0.1, the image was built on `bellsoft/liberica-openjdk-debian` (Debian 12, JDK). Debian publishes no
fix for a number of HIGH and CRITICAL vulnerabilities of its packages, so a scan of that image reports them although a
new build can't remove them.

## Paths

| Path                         | Content                                                                                                  |
|------------------------------|----------------------------------------------------------------------------------------------------------|
| `/config/application.yaml`   | The [configuration](configuration.md) of Matchbox (optional).                                            |
| `/config/fhir-settings.json` | The [settings file of the validator](https://confluence.hl7.org/display/FHIR/Using+fhir-settings.json) (optional). |
| `/database`                  | The default H2 database.                                                                                 |
| `/home/matchbox`             | The package cache (`.fhir/packages`) and the cache of the terminology server (`txCache`).                |

The user `matchbox` can write to `/database`, `/config`, `/home/matchbox` and `/tmp` only. `/` and `/matchbox.jar`
belong to `root`. Because the user is numeric, Kubernetes can check `runAsNonRoot: true` without `runAsUser`.

## Environment variables

| Variable           | Default value                                                                    | Description                                                                                         |
|--------------------|----------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------|
| `JDK_JAVA_OPTIONS` | `-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError -XX:+UseStringDeduplication` | The [options of the JVM](#jvm-options).                                                             |
| `HEALTHCHECK_URL`  | `http://localhost:8080/matchboxv3/actuator/health`                               | The URL called by the health check of the image. Change it if you change the port or the context path. |

All the [configuration parameters](configuration.md) can be given as environment variables too (e.g.
`MATCHBOX_FHIR_CONTEXT_TXSERVER`).

## Arguments

The arguments after the image name are passed to Matchbox as Spring Boot arguments, e.g.
`--matchbox.fhir.context.onlyOneEngine=true`. The Docker options (`-v`, `-e`, `-m`, …) go before the image name.

| Argument                                 | Description                                                                                                         |
|------------------------------------------|---------------------------------------------------------------------------------------------------------------------|
| `--hapi.fhir.only_install_packages=true` | Install the configured implementation guides into the database and stop (see [Build an image with pre-installed packages](../how-to/build-custom-image.md)). |

## JVM options {: #jvm-options}

The image sets the JVM options through the `JDK_JAVA_OPTIONS` environment variable.

| Default option                 | Effect                                                                                                                                                     |
|--------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `-XX:MaxRAMPercentage=70`      | The maximum heap is 70% of the memory limit of the container: a container with a limit of 4 GB (`-m 4g`) gets a heap of 2.8 GB. Without a memory limit, the heap is sized from the memory of the host. |
| `-XX:+ExitOnOutOfMemoryError`  | The JVM exits on the first `OutOfMemoryError` instead of continuing in an undefined state, so that the container can be restarted.                        |
| `-XX:+UseStringDeduplication`  | The garbage collector merges identical strings in the background, which reduces the memory needed by the validation engines.                              |

Setting `JDK_JAVA_OPTIONS` replaces the default: include a heap setting (`-XX:MaxRAMPercentage` or `-Xmx`),
`-XX:+ExitOnOutOfMemoryError` and `-XX:+UseStringDeduplication` together with any other option you add. Otherwise, the
JVM uses its default of 25% of the container memory and keeps running after an `OutOfMemoryError`.

`-Xmx` takes precedence over `-XX:MaxRAMPercentage`. A fixed `-Xmx` doesn't follow the memory limit of the container:
keep it well below the limit, because Matchbox also needs a substantial amount of memory outside the heap; otherwise the
container is killed when it exceeds its limit.

The recommended memory limit and the reasons for these defaults are in
[Memory and performance](../explanation/memory-and-performance.md).

## Health check

The image declares a `HEALTHCHECK` that calls `HEALTHCHECK_URL` every 10 seconds (timeout 3 seconds, start period
30 seconds, 3 retries) with BusyBox `wget`. Kubernetes ignores it: use probes on the
[health endpoints](../how-to/monitor-matchbox.md#health-checks) instead.

## Software Bill of Materials (SBOM) {: #sbom}

Each release from Matchbox 5.0.0 on publishes the SBOMs of the Docker image, of matchbox-server and of
matchbox-engine. They are public, no account is needed to get them.

| SBOM                | Format     | Contents                                                     | Where                                                                                       |
|---------------------|------------|--------------------------------------------------------------|---------------------------------------------------------------------------------------------|
| Docker image        | SPDX 2.3   | the operating system packages (Alpine from 5.0.2 on, Debian before), the Java runtime and the Java libraries, for each platform | attestation of the image in `ghcr.io/ahdis/matchbox:<tag>`                                  |
| matchbox-server     | CycloneDX  | the Java libraries in `matchbox.jar`                         | asset `matchbox-server-<version>.cdx.json` of the [GitHub release](https://github.com/ahdis/matchbox/releases), and `/matchboxv3/actuator/sbom/application` of a running server |
| matchbox-engine     | CycloneDX  | the Java libraries of the library                            | Maven Central, `matchbox-engine-<version>-cyclonedx.json` next to the jar                   |

Only the SBOM of the image contains the operating system and the Java runtime of the container, for example the Alpine
packages that a CVE of the operating system affects.

### The SBOM of the image

The attestation is read with Docker's `buildx`, here the SBOM of `linux/amd64` of the image of 5.0.2 to a file:

```bash
docker buildx imagetools inspect ghcr.io/ahdis/matchbox:v5.0.2 \
  --format '{{ json (index .SBOM "linux/amd64").SPDX }}' > matchbox-5.0.2.spdx.json
```

Without the `index`, `--format '{{ json .SBOM }}'` prints the SBOMs of all platforms, keyed by the platform.

To check the SBOM for known vulnerabilities, use a scanner that reads the operating system from it, such as
[Grype](https://github.com/anchore/grype): `grype sbom:matchbox-5.0.2.spdx.json`. Trivy doesn't find the operating
system in this SBOM and checks only the Java libraries (`trivy sbom` warns `Unsupported os`). With Trivy, scan the
image itself, or create a CycloneDX SBOM of the image with Trivy and scan that:

```bash
trivy image ghcr.io/ahdis/matchbox:v5.0.2
trivy image --format cyclonedx --output matchbox-5.0.2.cdx.json ghcr.io/ahdis/matchbox:v5.0.2
trivy sbom matchbox-5.0.2.cdx.json
```

Scanners don't always report the same vulnerabilities, since they read different advisory databases. For example, a
GitHub advisory without the affected versions of a package is found by Grype (from the NVD) but not by Trivy.

### The SBOM of matchbox-server and matchbox-engine

```bash
# from the GitHub release
curl -LO https://github.com/ahdis/matchbox/releases/download/v5.0.2/matchbox-server-5.0.2.cdx.json
# from a running server, the version it runs
curl -o matchbox-server.cdx.json http://localhost:8080/matchboxv3/actuator/sbom/application
# from Maven Central
curl -O https://repo1.maven.org/maven2/health/matchbox/matchbox-engine/5.0.2/matchbox-engine-5.0.2-cyclonedx.json
```

The actuator endpoint is there if it is exposed (`management.endpoints.web.exposure.include`, all endpoints in the
default configuration). When you restrict the exposed endpoints (see
[Restrict access](../how-to/secure-production-deployment.md#restrict-access)), add `sbom` to the list to keep it, e.g.
`health,info,metrics,sbom`.

### Images built on the Matchbox image

An image built `FROM ghcr.io/ahdis/matchbox` doesn't inherit the attestation: build it with its own SBOM, see
[Build an image with pre-installed packages](../how-to/build-custom-image.md#add-an-sbom).

## Sample configurations

The repository contains sample configurations in the
[`with-*` directories](https://github.com/ahdis/matchbox/tree/main/matchbox-server) of `matchbox-server`:

| Directory        | Content                                                                                      |
|------------------|----------------------------------------------------------------------------------------------|
| `with-settings`  | A configuration with a `fhir-settings.json` file                                             |
| `with-oneengine` | Development mode (`onlyOneEngine`), FHIR R4 only                                             |
| `with-postgres`  | PostgreSQL database with docker-compose, no implementation guide                             |
| `with-preload`   | The Swiss implementation guides of the public test server, with PostgreSQL and docker-compose |
| `with-ch`        | Swiss CH Core and CH EPR FHIR                                                                |
| `with-elm`       | Swiss CH ELM (laboratory reporting)                                                          |
| `with-eprik`     | IPS, EU laboratory, CH Core, CH Lab Report and CH ELM                                        |
| `with-alis`      | Swiss CH ALIS                                                                                |
| `with-ips`       | International Patient Summary (IPS)                                                          |
| `with-cda`       | CDA logical model with FHIR R4                                                               |
| `with-cda-r5`    | CDA logical model with FHIR R5                                                               |
| `with-gazelle`   | IHE profiles (MHD, PIXm, PDQm, BALP, …) and IPS, for the IHE Gazelle integration             |
| `with-ca`        | Canadian PS-CA, with a terminology server that requires authentication                       |
| `with-ans`       | French ANS and MyHealth@EU laboratory                                                        |
| `with-fr`        | French terminology server                                                                    |
| `with-eu`, `with-it`, `with-oo`, `with-who` | Other national and project configurations                              |
