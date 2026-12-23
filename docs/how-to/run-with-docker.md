# Run Matchbox with Docker

This guide shows how to run matchbox-server as a Docker container with your own configuration. The image, its
environment variables and its JVM options are described in the [Docker image reference](../reference/docker-image.md).

## Start a container

```bash
docker run -d --name matchbox -p 8080:8080 -m 4g \
  -v "${PWD}/config:/config" \
  ghcr.io/ahdis/matchbox:latest
docker logs --follow matchbox
```

When the log shows `Finished engines during startup`, Matchbox is ready (the earlier line
`A FHIR has been lit on this server` is logged before the implementation guides are installed and the engines are
created):

- FHIR API: [http://localhost:8080/matchboxv3/fhir/metadata](http://localhost:8080/matchboxv3/fhir/metadata)
- web interface: [http://localhost:8080/matchboxv3/](http://localhost:8080/matchboxv3/)

Use a version tag (e.g. `v5.0.1`) instead of `latest` for a reproducible setup.

## Provide the configuration

The `config` directory mounted at `/config` contains:

- `application.yaml`: the configuration of Matchbox (implementation guides, terminology server, validation settings),
  see the [configuration reference](../reference/configuration.md);
- `fhir-settings.json` (optional): the [settings of the FHIR validator](https://confluence.hl7.org/display/FHIR/Using+fhir-settings.json),
  e.g. the credentials of a terminology server, see
  [Configure a terminology server](configure-terminology-server.md#authentication).

The [`with-*` directories](https://github.com/ahdis/matchbox/tree/main/matchbox-server) of the repository contain
sample configurations for different use cases (Swiss IGs, IPS, CDA, Gazelle, …).

### Example: your own `application.yaml` {: #own-application-yaml}

Create a directory `config` with a file `application.yaml`, here with the International Patient Summary and tx.fhir.org
as terminology server (the configuration of the tutorial [Run your own Matchbox](../tutorials/run-your-own-matchbox.md)):

```yaml
hapi:
  fhir:
    implementationguides:
      fhir_r4_core:
        name: hl7.fhir.r4.core
        version: 4.0.1
        url: classpath:/hl7.fhir.r4.core.tgz
      ips:
        name: hl7.fhir.uv.ips
        version: 1.1.0
matchbox:
  fhir:
    context:
      txServer: http://tx.fhir.org
```

Start the container from the directory that contains `config`:

```bash
docker run -d --name matchbox -p 8080:8080 -m 4g \
  -v "${PWD}/config:/config" \
  ghcr.io/ahdis/matchbox:latest
```

The image reads `/config/application.yaml` in addition to the default configuration of Matchbox, so the file only needs
the parameters that you change: the values in it replace the defaults, the other parameters keep their default value.

To mount only the file, e.g. when it isn't in a directory of its own, mount it at `/config/application.yaml`
(read-only with `:ro`):

```bash
docker run -d --name matchbox -p 8080:8080 -m 4g \
  -v "${PWD}/my-matchbox.yaml:/config/application.yaml:ro" \
  ghcr.io/ahdis/matchbox:latest
```

With Docker Compose, the same in a `docker-compose.yml` next to the `config` directory, started with
`docker compose up -d`:

```yaml
services:
  matchbox:
    image: ghcr.io/ahdis/matchbox:latest
    container_name: matchbox
    ports:
      - "8080:8080"
    mem_limit: 4g
    volumes:
      - ./config:/config
```

### Check that the configuration is used

Matchbox starts with its default configuration, without an error, if it doesn't find `/config/application.yaml`.
Check that it has read your file:

- `docker exec matchbox cat /config/application.yaml` shows the content of your file;
- if the file sets `txServer`, the log shows it (`docker logs matchbox | grep "Terminology server"` shows
  `Terminology server http://tx.fhir.org`, not `Terminology server n/a`), once the implementation guides are installed;
- the implementation guides of the file are listed at
  [http://localhost:8080/matchboxv3/fhir/ImplementationGuide](http://localhost:8080/matchboxv3/fhir/ImplementationGuide)
  (with a database kept from an earlier start, the list also shows the implementation guides installed then: rely on
  the other checks).

If not, Docker didn't mount your file. `docker exec matchbox ls -l /config` then shows an empty `/config`, or
`application.yaml` as a directory, when:

- the source isn't a path: `-v config:/config` (or `-v my-matchbox.yaml:…`) mounts a named volume; use
  `"${PWD}/config"`;
- the source doesn't exist: Docker creates an empty directory in its place;
- the virtual machine of Docker on macOS or Windows doesn't share the directory with the host (Docker Desktop:
  _Settings_ › _Resources_ › _File sharing_; Colima shares only the home directory by default). Depending on the
  runtime, Docker refuses to start the container or mounts an empty directory.

Remove the container (`docker rm -f matchbox`), and the directory or volume that Docker created (`rmdir`,
`docker volume rm`), correct the path and start the container again.

### Single parameters

You can also set single parameters without a file:

- as Spring Boot arguments after the image name, e.g. `--matchbox.fhir.context.onlyOneEngine=true`;
- as environment variables before the image name, e.g. `-e MATCHBOX_FHIR_CONTEXT_TXSERVER=http://tx.fhir.org`.

## Choose the mode

- For **production** (a validation service), keep the default mode (one engine per implementation guide) and enable the
  [read-only mode](secure-production-deployment.md#read-only-mode).
- For **development** (writing maps or profiles), start with `--matchbox.fhir.context.onlyOneEngine=true`: you can then
  create and update conformance resources through the API. The changes are lost when the container stops.

See [Validation engines](../explanation/validation-engines.md) for the differences.

## Set the memory

Always give the container a memory limit (`-m 4g`, or `resources.limits.memory: 4Gi` in Kubernetes): the heap of the JVM
is sized from it. 4 GB is enough for a typical setup of implementation guides. See
[Memory and performance](../explanation/memory-and-performance.md) to size it for your setup, and
[JVM options](../reference/docker-image.md#jvm-options) to change the defaults, e.g. a fixed heap:

```bash
docker run -d --name matchbox -p 8080:8080 -m 4g \
  -e JDK_JAVA_OPTIONS="-Xmx2g -XX:+ExitOnOutOfMemoryError -XX:+UseStringDeduplication" \
  ghcr.io/ahdis/matchbox:latest
```

If the container is killed during the startup or under load (`Exited (137)`, `OOMKilled`), the memory limit is higher
than the memory that Docker itself has (e.g. the Docker Desktop VM), or too low for your implementation guides.

## Restart automatically

With the default JVM options, Matchbox exits on an `OutOfMemoryError`. Let Docker restart it:

```bash
docker run -d --name matchbox --restart unless-stopped -p 8080:8080 -m 4g ghcr.io/ahdis/matchbox:latest
```

In Kubernetes, use liveness and readiness probes on the [health endpoints](monitor-matchbox.md#health-checks).

## Keep the data

By default, Matchbox stores the installed packages in an H2 database in `/database` inside the container, and installs
them again when a new container starts. To keep them, either mount a volume at `/database`, use
[PostgreSQL](use-postgresql.md), or [build an image with the packages pre-installed](build-custom-image.md).

## Related

- [Load implementation guides](load-implementation-guides.md)
- [Monitor Matchbox](monitor-matchbox.md)
- [Secure a production deployment](secure-production-deployment.md)
- Blog: [Matchbox: from 12 GB to 4 GB](https://www.matchbox.health/blog/2026/matchbox-memory/), why 4 GB are enough
  since Matchbox 4.1.18
