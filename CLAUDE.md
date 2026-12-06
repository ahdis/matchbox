# matchbox

matchbox validates FHIR resources against profiles and implementation guides, transforms them with the FHIR mapping
language (StructureMap) and from CDA, and serves this as a FHIR server, a Java library, an MCP server and a web UI. The
documentation is in `docs/` (Diátaxis: tutorials, how-to, reference, explanation; published to
https://ahdis.github.io/matchbox/): configuration, operations, APIs, Docker and the architecture are described there,
not here.

## Modules

- `matchbox-engine`: the Java library (Maven Central `health.matchbox:matchbox-engine`), Java 17. `MatchboxEngine`
  validates and transforms; `R6Model` converts between the HAPI R5 model and the R6 model of org.hl7.fhir.core 7. The
  API uses the HAPI R4 model and, where it exposes the validator's model, the R6 model (`org.hl7.fhir.model.core`),
  with overloads for the HAPI R5 model.
- `matchbox-server`: the FHIR server, Java 21, Spring Boot 4, HAPI FHIR JPA server 9, Tomcat, H2 or PostgreSQL. Entry
  point `ca.uhn.fhir.jpa.starter.Application`, configuration `matchbox-server/src/main/resources/application.yaml`
  (see `docs/reference/configuration.md`). Own code in `ch.ahdis.matchbox` (providers, interceptors, terminology,
  packages, Gazelle and ITB APIs); the MCP server is in `ca.uhn.fhir.rest.server` (`AbstractMcpBridge`,
  `McpMatchboxBridge` and the other `Mcp*Bridge` classes) and `ca.uhn.fhir.jpa.starter.mcp`.
- `matchbox-frontend`: the Angular web UI. `npm start` serves it on port 4200 and proxies to a server on 8080;
  `npm run build-matchbox` builds it into `matchbox-server/src/main/resources/static`. Don't commit that build: a
  workflow builds and commits it when a frontend change is merged (see `docs/how-to/build-from-source.md`).
- `docs/`: ProperDocs (`properdocs.yml`). A new page goes into the `nav` of `properdocs.yml`; a moved page gets a
  redirect from its old address (`redirects` plugin).

The versions of the dependencies are in the POMs and `package.json`; don't repeat them in documents.

## Patched classes

matchbox carries patched copies of classes it can't change otherwise:

- org.hl7.fhir.core classes in `matchbox-engine/src/main/java/org/hl7/fhir/**`, copied by `updatehapi.sh`, the patches
  listed in the table of `udpatecoreversion.md` (which also describes the core update), and
  `matchbox-server/.../org/hl7/fhir/services/utilities/HTMLClientLogger` (a rewrite of the core class).
- HAPI FHIR classes in `matchbox-server/src/main/java/ca/uhn/fhir/**` and `org/hl7/fhir/**` (e.g. `HapiWorkerContext`
  of DSTU3, R4, R4B and R5, `WorkerContextValidationSupportAdapter`, `BaseParser`, `JpaConfig`, `PackageLoaderSvc`,
  `TermReadSvcImpl`).
- Code from hapi-fhir-jpaserver-starter (the `upstream` remote): `ca/uhn/fhir/jpa/starter/**`, `jpa/mdm/MdmConfig*` and
  the MCP bridges in `ca/uhn/fhir/rest/server`. Largely matchbox's own code by now, but changes to files that still
  follow a starter file are marked like patches.
- Matchbox's own, although in these packages: the `Mb*` classes in `ca/uhn/fhir/jpa/**`.

Before changing one, read `.claude/rules/patched-classes.md` (it loads by itself when you open such a file, but not
when you only read a diff). A patch that fixes a bug of org.hl7.fhir.core also goes upstream: see the `fhir-core-pr`
skill in `ahdis/org.hl7.fhir.core` (`../org.hl7.fhir.core`, `.claude/skills/fhir-core-pr`).

## Build and test

- `mvn -B install -DskipTests` builds everything (the server needs the engine installed). `mvn test` in
  `matchbox-engine` or `matchbox-server`, a single class with `-Dtest=<Class>`. CI runs `mvn verify`
  (`.github/workflows/maven.yml`) and the integration tests (`integration_tests.yml`).
- After changing a test, run it and report the result. See `.claude/rules/tests.md`.
- The server tests start Spring contexts and load packages, they take minutes: say which ones you run and why.

### Test implementation guide (`matchbox.health.test.ig.r4`)

Tests that need an IG (profiles, examples, a package to load into an engine) use the matchbox test IG instead of a real
IG, so they don't depend on the content of external packages:

- **Source**: https://github.com/ahdis/matchbox-test-ig (usually checked out next to this repository, as
  `../matchbox-test-ig`), FSH/SUSHI + IG Publisher, canonical `http://matchbox.health/ig/test/r4`, FHIR 4.0.1,
  depends on `hl7.fhir.uv.xver-r5.r4#0.1.0`, `hl7.terminology.r4` and `hl7.fhir.uv.extensions.r4`
- **Package**: `matchbox.health.test.ig.r4-0.3.2.tgz` (the `output/package.tgz` of the IG Publisher build), copied to
  - `matchbox-server/src/test/resources/`: loaded in `application-test-r4.yaml` (`classpath:/…`), used by
    `MatchboxApiR4Test`, `GazelleApiR4Test`, `MbInstalledStructureDefinitionIsCurrentTest`
  - `matchbox-engine/src/test/resources/`: loaded with `MatchboxEngine.loadPackage(InputStream)`, see `Issue608Test`
- **Content**: profiles `practitioner-identifier-required`, `practitioner-identifier-version-different-then-ig`,
  `encounter-ext-r5` (R5 extensions in R4), `document-bundleA`/`B`/`C` and `document-compositionA`/`B`/`C`, examples
  and TestScripts
- **Dependencies**: the test IG and matchbox-engine (`PACKAGE_R4_TERMINOLOGY`, `PACKAGE_R4_UV_EXTENSIONS` in
  `MatchboxEngine`) both use the latest version of `hl7.terminology.r4` and `hl7.fhir.uv.extensions.r4`, and it has
  to be the same one: with another version the test server downloads the packages from the registry at startup.
  When a new version of one of the two packages is released, update the bundled package and the test IG (new
  version with the same dependency) in the same pull request
- **Changes**: add what the test needs to the test IG, raise the version in `sushi-config.yaml` (every build that
  goes into this repository has its own version, see the README and `CHANGELOG.md` of the test IG), build it, run
  its `dist.sh` (checks the dependencies, copies the new package to both test resource folders and removes the old
  one) and update the references to the version (e.g. grep for `matchbox.health.test.ig.r4`)

## Users of the code

Other projects use matchbox, so "no callers in this repo" doesn't mean unused: `matchbox-engine` is a library on Maven
Central (its public API, e.g. `MatchboxEngine` and its builder, is used by others), and the Docker image is the base of
deployments such as the FOPH's `matchbox-ch-elm`. Say so in the PR when a change removes or changes public API of the
engine, a configuration property or the behaviour of an endpoint, and add it to the changelog.

## Git and pull requests

- `origin` is `ahdis/matchbox`, `upstream` is `hapifhir/hapi-fhir-jpaserver-starter`. **Always create PRs against
  `ahdis/matchbox`**: `gh pr create --repo ahdis/matchbox`.
- **Branches**: `main` is matchbox 5 (Spring Boot 4, org.hl7.fhir.core 7, HAPI FHIR 9) and the only development
  branch, all PRs target it. matchbox 4.x ended with 4.1.21 (tag `v4.1.21`).
- **Every PR includes an update to `docs/changelog.md`**: a summary of the changes under the release version at the
  top of the file.
- **Before opening a PR, run `/pre-pr-review`**, and again after code changes to an open PR. It reviews the branch in
  a fresh context and reports the verified findings.
- Releases: the `release` skill.

See `.claude/README.md` for the Claude Code skills, agents and rules of this repository.
