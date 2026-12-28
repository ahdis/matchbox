2026/12/xx Release 5.0.4

- Security: the API key of the LLM for one `$validate` request can be given in the HTTP header `Matchbox-LLM-API-Key`,
  which isn't recorded with the URL (browser clients may send it: it is an allowed CORS header); the parameter
  `llmApiKey` still works, and Matchbox records its value as `REDACTED` in the access log (`fhirtest.access`) and in the
  OpenTelemetry traces (`llmApiKey` is added to
  `otel.instrumentation.sanitization.url.experimental.sensitive-query-parameters` in the default configuration; a
  configuration that sets this property has to add it). Documentation: the guide to the AI analysis gives the API key as
  an environment variable first (#746)
- Upgrade to FHIR Core [7.0.11](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.11) (from 7.0.10),
  e.g. regexes in content are checked for catastrophic backtracking (ReDoS) without running them; the status of what
  a resource depends on (draft, active, retired, experimental) is checked; `ImplementationGuide.global` is ignored, a
  resource is no longer validated against the global profiles of the loaded IGs; a code enumerated more than once in
  a ValueSet is a warning; when a terminology server can't answer, the result is a server error and not "the code is
  not in the value set", and the failure is forgotten after 10 minutes; the terminology cache has a new version, so an
  existing cache folder is cleared when first used. The `InstanceValidator` was reorganised for multi-threading: a
  validator has no settings of its own any more, they're passed to each validation, and `MatchboxEngine` validates
  this way. The matchbox patches are merged into the new core classes, the document bundle validation (#348) and the
  matchbox policy advisor (example URLs in references) are adapted to the new validator, the separate terminology
  cache of an engine copy and its cache keys with the code system version (#721) are kept
- matchbox-engine API change: `MatchboxEngine.getValidator(FhirFormat)` returns a validator of the new kind (from
  `ValidationEngine`): it has no settings, its deprecated setters and getters (e.g. `setAnyExtensionsAllowed()`,
  `getExtensionDomains()`, `isAllowExamples()`) and its deprecated `validate()` methods without a `ValidationFrame`
  throw. Pass the settings of `getValidatorSettings()` (which contain the extensions the engine allows) in a
  `ValidationFrame`. `ValidationControl` (`getValidationControl()`, `setValidationControl()`) is gone, as are the
  retry count of the terminology clients and `HTMLClientLogger` in `org.hl7.fhir.services.utilities` (now in
  `org.hl7.fhir.utilities`). `getContext().newValidator()` throws: core 7.0.11 removed the `InstanceValidatorFactory`
  that the engine set on its context
- matchbox-engine: the extensions the engine allows (`setAnyExtensionsAllowed()`, `getExtensionDomains()`) are added to
  those of the `InstanceValidatorParameters` of a validation (`getValidatorSettings(parameters)`). Before, a
  validation with explicit parameters (e.g. `validate(location, source, format, parameters, record)`) used only the
  extensions of the parameters, and one without (e.g. `validate(stream, format, profile)`) only those of the engine
- matchbox-engine: `FHIRPathHostServices` is no longer a patched copy of the core class: `resolve()` in the Bundle
  (#359) and `conformsTo()` of the FML transforms are in `MatchboxFHIRPathHostServices`, which
  `MatchboxStructureMapUtilities` installs with `StructureMapTools.setHostServices()` (new in core 7.0.11)
- matchbox-engine: `MatchboxEngine.evaluateFhirPath()` evaluates with a validation context and the settings of the
  engine: `conformsTo()` threw a NullPointerException, and `resolve()` found no resource (also not in the Bundle of
  the input). This also changes the results of the FHIRPath service of the ITB API
- FML transformations: `conformsTo()` in a map run by `transform(String, String)` and its overloads inherited from
  `ValidationEngine`, and by `transformVersion`, validates with the host services of core 7.0.11 that can validate
  (`ValidatingFHIRPathHostServices`, with the default settings of the validator); the other transforms of matchbox
  validate with the settings of the engine
- Tests: `Issue721Test` checks the cache keys with the code system version (validation and subsumption) with a code
  system whose content isn't in the engine (`content` `not-present`): since core 7.0.11 the key also contains a hash
  of the content of a code system that is in the engine, which tells two versions apart too. `ValidatorSettingsTest`
  checks that a reference to an example URL isn't fetched with `allowExampleUrls`, and the extensions of the engine and
  of the parameters; `HTMLClientLoggerTest` the HTML log of the terminology requests. `FhirMappingLanguageTests`
  checks that `conformsTo()` in a map validates with the extension domains of the engine, `R4ValidationTests`
  `resolve()` and `conformsTo()` in `evaluateFhirPath()`
- matchbox-engine: `com.github.spotbugs:spotbugs-annotations` is a provided, optional dependency (the core classes
  matchbox patches use `@SuppressFBWarnings`), as in org.hl7.fhir.core; it isn't part of the distributed software
- matchbox-server: the HTML log of the terminology requests (`txLog` ending in `.html`) is written with the
  thread-safe logger of core 7.0.11: an entry is written when its response arrives, so the requests are in the order
  they finished, and headers that carry secrets are masked. The summary of a `ValueSet/$validate-code` request shows
  the value of the `url` parameter (it showed `UriType[...]`), and is also made for a request larger than the 100 KB
  of it that are written
- Validation: the `ig` parameter of `$validate` (also of the MCP tool `validate-fhir-resource`) and the `ig` input of
  the ITB API select an engine with the FHIR version of that implementation guide, as a validation without it does
  (where the profile selects the guide), see [how an engine is
  chosen](explanation/validation-engines.md#how-an-engine-is-chosen). The engine had the FHIR version of the server:
  an R5 guide on an R4 server (with `hl7.fhir.r5.core`) was validated with an R4 engine, which reads its resources as
  R4, an R4 guide on an R5 server with an R5 engine. This also concerns the web UI, which sends `ig` when a guide is
  selected. A request with `fhirVersion` keeps it if it is another FHIR version than the server's: the web UI sends
  the server's with every request, so that one gives the FHIR version of the guide. The core API is unchanged (`sv`,
  otherwise the FHIR version of the first guide). The engines of the guides in `igsPreloaded` are created for the FHIR
  version of the guide too, so that these requests use them: a preloaded R4B or R5 guide on an R4 server now has an
  R4B or R5 engine, and may give other validation results
- Documentation: [Run Matchbox with Docker](how-to/run-with-docker.md#own-application-yaml) has an example of an own
  `application.yaml`, mounted as a directory or as a single file, with Docker Compose, and how to check that Matchbox
  has read it (it starts with its defaults, without an error, when `/config` is empty)
- Build: a `.gitattributes` keeps the Java sources at LF line endings in every working copy, also on Windows with
  `core.autocrlf=true`, as org.hl7.fhir.core does since hapifhir/org.hl7.fhir.core#2958. The guide for the core update
  (`udpatecoreversion.md`) says for which core releases the line endings still have to be converted (#728)
- Documentation: the examples of the AI analysis use current models (`gpt-6-luna` instead of `gpt-4o-mini`, which
  OpenAI retires on 14 January 2027, and `claude-sonnet-5-6` instead of the retired `claude-3-5-sonnet-20241022`), and
  the configuration reference says to check the deprecations of the provider; matchbox passes the model name to the
  provider as it is, so no code changes (#641)
- Security: reactor-core 3.8.10 (from 3.8.6, through Spring AI of the MCP server) fixes CVE-2026-47863 and
  CVE-2026-47857 (both MEDIUM, denial of service in the `bufferTimeout` and `windowTimeout` operators)
- Documentation: the sample configuration `with-oneengine` has no placeholder for the API key of the LLM, which is set
  as the environment variable `MATCHBOX_FHIR_CONTEXT_LLM_APIKEY` (#746)

2026/12/22 Release 5.0.3

- Documentation: the [SBOMs](reference/docker-image.md#sbom) of the Docker image, matchbox-server and matchbox-engine,
  where they are and how to get them, how to check the SBOM of the image for vulnerabilities (Trivy doesn't find the
  operating system in the SPDX attestation, Grype does), and how to [add an SBOM](how-to/build-custom-image.md#add-an-sbom)
  to an image built on the Matchbox image
- Security: Tomcat 11.0.30 (from 11.0.27), the version of Spring Boot 4.0.11, fixes CVE-2026-116561 and
  CVE-2026-118028 (CRITICAL) and CVE-2026-116600, CVE-2026-116830, CVE-2026-118233, CVE-2026-118436,
  CVE-2026-117517 and CVE-2026-106012 (HIGH). Grype reports them in the SBOM of the 5.0.2 image, Trivy and Dependabot
  don't: their GitHub advisories don't list the affected versions. Most concern features that matchbox doesn't use
  (Jakarta Authentication, the `RedirectValve` and `LoadBalancerDrainingValve`, the CGI servlet,
  `security-role-ref`), the others are denial of service issues of HTTP/2, HTTP upgrade and WebSocket. matchbox
  doesn't enable HTTP/2 (`server.http2.enabled`) or WebSockets (`hapi.fhir.websocket_enabled`) by default
- Security scans: the security checks of a pull request, the release workflow and the daily scan of the released
  image also scan the image with [Grype](https://github.com/anchore/grype), in addition to Trivy. A HIGH or CRITICAL
  vulnerability with a fix that Grype finds stops the release; the security checks and the daily scan report it in
  the Security tab (categories `grype-image` and `grype-release`), the daily scan also on Zulip, with the findings of
  Trivy and Grype on a line each. The scanners read different advisory databases: Grype reported the CVEs of Tomcat
  11.0.27 in 5.0.2 (e.g. CVE-2026-116561), whose GitHub advisories don't list the affected versions, so that Trivy and
  Dependabot don't report them
- Upgrade to Spring Boot 4.0.11 (from 4.0.9), with Spring Framework 7.0.12 (from 7.0.10) and Micrometer 1.16.10, the
  versions of Spring Boot 4.0.11 (`micrometer-core` and `micrometer-commons` were held at 1.16.7, below the
  `micrometer-observation` of Spring Boot)

2026/12/21 Release 5.0.2

- Documentation: [Validate resources](how-to/validate-resources.md#validate-from-other-tools) has an example in
  Java that validates with matchbox-server (the HTTP client of the JDK and HAPI FHIR to parse the result). The page
  includes the code of `ValidateWithHttpClient` in the tests of matchbox-server, which `MatchboxApiR4Test` runs
- Docker image: the base image is `eclipse-temurin:25-jre-alpine` (Alpine Linux, `apk upgrade`), not
  `bellsoft/liberica-openjdk-debian:25` (#729). The Debian 12 image had 96 HIGH or CRITICAL findings (31 CVEs) for
  which Debian publishes no fix, one of them CRITICAL (zlib CVE-2023-45853); the Alpine image has none. The 5.0.1
  image also has HIGH findings for which Debian has published an update since, which the daily scan has reported since
  16 December: shadow-utils CVE-2026-150246 (packages `login` and `passwd`) and expat CVE-2026-113351,
  CVE-2026-115506, CVE-2026-117610, CVE-2026-118370 and CVE-2026-137992. The image of this release has no Debian
  packages. Images built
  `FROM ghcr.io/ahdis/matchbox` that use `apt-get`, `bash` or `curl` have to change: Alpine has `apk`, BusyBox `sh`
  and `wget`, and musl instead of glibc. The image has a JRE instead of a JDK, so `jcmd`, `jstack`, `jmap` etc. are no
  longer in it. The health check uses `wget` instead of `curl`. See
  [Docker image](reference/docker-image.md#operating-system)
- Docker image: the user `matchbox` no longer owns `/`, so it can't replace `/matchbox.jar` or other files in `/`
  anymore; it writes to `/database`, `/config`, its home and `/tmp`. A derived image or a deployment that has the
  server write elsewhere in `/` has to use one of these folders or a volume. The image sets the user as
  `USER 1000:1000` (the UID and GID haven't changed, volumes of earlier images keep working), so that Kubernetes can
  check `runAsNonRoot`
- FML transformations: the limits of a transformation, 1,000,000 rules and 60 seconds since org.hl7.fhir.core 7
  (matchbox 5.0.0), can be set with `matchbox.fhir.context.transformMaxRules` and `transformMaxExecutionMillis` (`0`
  for no limit), and in matchbox-engine with `MatchboxEngine.setTransformMaxRules` and
  `setTransformMaxExecutionMillis` (#731). A correct map reached the rule limit with a large input, e.g. a `Bundle`
  with 50,000 entries, which matchbox 4 transformed. The defaults stay the same. The limits apply to all
  transformations of the engine, also to `transform(String, String)` and its overloads inherited from
  `ValidationEngine` and to `transformVersion`, which `MatchboxEngine` now overrides
- Integration tests ([matchbox-int-tests](https://github.com/ahdis/matchbox-int-tests)): the Swiss IGs of December
  2026, ch-emed 6.0.1, ch-ips 2.0.1 and ch-core 7.0.0, and the released ch-elm 1.16.0 instead of its CI build, which
  is 1.17.0 now and made the ch-elm test fail since 17 December
- Security scans: the scan of the code and of the Docker image (`security.yml`) and the daily scan of the released
  image (`scheduled_scans.yml`, HIGH and CRITICAL) report only findings that have a fix again, as the release
  workflow does. Since 5.0.1 they also reported findings without a fix (e.g. Debian packages without an update):
  the daily scan failed and posted to Zulip every day for findings that a new release can't fix. The findings
  without a fix are no longer listed in the Security tab either
- Security scans: the Zulip message of the daily scan of the released image links each finding, a CVE to the NVD, a
  GitHub advisory to github.com/advisories and another ID to the page Trivy gives for it, and marks the CRITICAL ones
  with ❕
- matchbox-engine: the `ch.ahdis.matchbox` packages are `@NullMarked` (JSpecify): parameters and return values are
  non-null unless they're annotated `@Nullable` (e.g. `getStructureDefinitionR6()`, `createSnapshot()`,
  `getCanonicalResource()` may return null). The `jakarta.annotation` `@Nonnull` and `@Nullable` of `MatchboxEngine`
  are replaced, and `org.jspecify:jspecify` is a new dependency of the engine
- matchbox-engine API change: `transform()` to a string returns null no more when the StructureMap isn't found, it
  throws a `FHIRException` that names the map. `transform()` from a `ByteProvider` (and with it `transformToFhir()`
  and `CdaMappingEngine.transformCdaToFhir()`) throws a `FHIRException` instead of a NullPointerException when the
  StructureMap, the source StructureDefinition or the context of the map's FHIR version isn't found, and
  `transform()` from an `Element` throws a `FHIRException` instead of an `Error` when the StructureMap isn't found

2026/12/14 Release 5.0.1

- Security: Thymeleaf 3.1.7 (from 3.1.5) brings ognl 3.4.17 instead of 3.3.4 (CVE-2026-113730); the image of this
  release has the Debian updates of util-linux (CVE-2026-53613) and glibc (CVE-2026-136270) that the 5.0.0 image
  lacks. The 503 of `/core/validate` answers with a fixed message instead of the message of the exception (CodeQL
  `java/error-message-exposure`). The daily scan of the released image uploads its findings to the Security tab
  (category `trivy-release`), not only to Zulip. The release workflow only stops a release for a HIGH or CRITICAL
  finding that has a fix; the daily scans still report findings without one
- Validation: without a terminology server (`txServer: n/a`) or with `txServerCache: false`, an engine for an IG
  shared the terminology cache of the main engine (#721); `txServerCache: false` doesn't turn off the cache for the
  validation of several codes at once. With two versions of a package that have different versions of a code system,
  the result of the validation of a Coding without a version depended on the engine that had validated the code
  first. With a terminology server and `txServerCache: true`, the engines share the cache folder, and a result of the
  terminology server or a subsumption test saved by one engine was used by the others. The cache key of the
  validation of a Coding without a version and of a subsumption test now contains the version of the code system
  that the engine has; results saved before for such a Coding aren't found anymore and are asked again. The key of
  an expansion doesn't contain the code system versions yet
- matchbox-engine API change: a copy of an engine (`new MatchboxEngine(engine)`) shared the terminology cache of the
  original, including its folder. It now has its own cache, in memory only until `useTxCacheFolder()` is called on
  the copy (#721)
- matchbox-engine: `MatchboxEngine.validate()` without a profile (`profileUrl` null) validates against the resource
  type only, as documented; it threw a NullPointerException after the validation. An unknown profile throws a
  `FHIRException` that names the profile, instead of a NullPointerException
- Tests: `FetchCacheTest` checks that a copy from the fetch cache keeps what the composer doesn't write (the
  definition of an additional resource, the parser's source JSON, `webPath`, `ignorePropertyOrder`), and that
  `resolve()` of a URL that isn't found is fetched again in the same validation (hapifhir/org.hl7.fhir.core#2711,
  in core 7.0.10)
- Upgrade to FHIR Core [7.0.10](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.10) (from 7.0.9),
  e.g. stricter checks: FHIRPath type names in `is`, `as` and `ofType` are case sensitive (`as String` is
  `System.String`), narratives are read as a browser reads them (xhtml that an XML reader and a browser read
  differently is reported), the expansion in a ValueSet is compared with the validator's own expansion of the
  compose, `xml`, `json` and `ttl` are only accepted in `CapabilityStatement.format`; html in markdown is reported as
  CommonMark reads it; a FHIRPath sweep (equality, `div` and `mod`, Quantity arithmetic, `toDate()`, function
  arguments evaluated against `$this` in the R4 and R4B engines). The fetch cache of `resolve()`, the OID registry
  loaded once and the copy of the narrative in `Element.copy()` are done upstream: the matchbox patches are removed,
  and `MatchboxEngine` uses the fetch cache of `ValidationEngine` (`setFetchCacheMaxSize()`,
  `getFetchCacheUrls()` and `clearFetchCache()` are kept). The R4 and R4B search parameter extractors keep
  evaluating function arguments against the function's input, as HAPI FHIR does
- Development: the Claude Code setup follows the one of org.hl7.fhir.core. `/pre-pr-review` reviews a branch with
  fresh-context `matchbox-reviewer` agents before a PR (patched core and HAPI FHIR classes, concurrency, endpoints,
  validation results, tests), rules for the patched classes, the per-version copies and the tests load with the
  files they apply to, the `regex` skill checks regexes for ReDoS. `CLAUDE.md` is shorter and points to `docs/` and
  `.claude/README.md`; it was named `Claude.md`, which Claude Code only found on a case-insensitive file system
- Upgrade to FHIR Core [7.0.9](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.9) (from 7.0.8), e.g.
  stricter checks: txt-1 (`htmlChecks()`) fails a narrative with a `p`, table or list inside a `p`, and FHIRPath
  `extension()` is typed as a collection, which may raise new warnings on invariants that treat `extension('x')` as a
  single item; `SCT_MEDICATION_WRONG` is a warning instead of an error, and SNOMED CT product name concepts are
  accepted as medication codes; a Coding with a system but no code is reported as "No code provided" instead of an
  unknown code system; Bundle fullUrl / id issues are reported at their entry instead of `entry[0]`; terminology:
  value set filters on `inactive`, `deprecated`, `status` and `notSelectable` whether or not the code system declares
  these properties, code systems that aren't case sensitive, an `$expand` of a value set the terminology server has
  cached names it by url instead of sending it again; faster validation of large bundles (message de-duplication).
  The matchbox patches were merged with a three-way merge, none of them changed
- ci: the release workflow also starts `Publish documentation` (`documentation.yml`) on the new tag. The tag is created
  with the `GITHUB_TOKEN`, which doesn't trigger the workflow, so the documentation and the Javadoc weren't published
  for the releases 4.1.19 to 5.0.0

2026/11/30 Release 5.0.0

matchbox 5 is based on Spring Boot 4, HAPI FHIR 9 and org.hl7.fhir.core 7. The main changes since 4.1.21 are listed
here, the details are in the sections of the release candidates 5.0.0-rc1 to 5.0.0-rc6 below.

Platform

- The Docker images are published to the GitHub container registry only: `ghcr.io/ahdis/matchbox`
  ([#659](https://github.com/ahdis/matchbox/issues/659)). Use `ghcr.io/ahdis/matchbox:v5.0.0` (or `:latest`) instead
  of `europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox`: the Google Artifact Registry keeps the images up to
  4.1.21, but doesn't get the images from 5.0.0 on. The `latest` tag is only moved by a release (`vX.Y.Z`), not by a
  pre-release (e.g. `v5.1.0-alpha1`, `v5.1.0-rc1`)
- Spring Boot 4.0.9 and Spring Framework 7.0.10 (fixes `spring-webmvc`
  [CVE-2026-47884](https://github.com/ahdis/matchbox/security/dependabot/420)), with Hibernate ORM 7.2, Jakarta EE 11,
  Jackson 3 and JUnit 6
- HAPI FHIR 9.0.0 from Maven Central. The release candidates used the build `8.13.15-pr8189-1` of
  hapifhir/hapi-fhir#8189 from GitHub Packages: building matchbox doesn't need a GitHub token with `read:packages`
  anymore, and `matchbox-engine` is published to Maven Central again. The patched HAPI FHIR classes are updated to
  9.0.0 (`JpaConfig`, `PackageLoaderSvc`, `TermReadSvcImpl`, `NpmPackageVersionResourceEntity`,
  `WorkerContextValidationSupportAdapter` and the `HapiWorkerContext` of R4, R4B and R5)
- Matchbox runs on Tomcat 11.0.27 instead of Undertow, which Spring Boot 4 doesn't support anymore. The
  `server.undertow.max-http-post-size` setting isn't needed anymore
- org.hl7.fhir.core [7.0.8](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.8) (from 6.10.4): the
  validator, the FHIR mapping language and the worker context are based on the versionless R6 modules
  (`org.hl7.fhir.model`, `org.hl7.fhir.services`, `org.hl7.fhir.standalone`) instead of `org.hl7.fhir.r5`, with new
  checks of the validator and changes in the terminology handling, see 5.0.0-rc1 and 5.0.0-rc4. Since 7.0.7 the
  validator reports a value set as not valid when it lists codes that a complete code system doesn't have; matchbox
  doesn't apply this to `urn:ietf:rfc:3986`, where every URI is a code (the IHE format codes list URIs, and
  `conformsTo()` failed for the IHE MHD DocumentReference profiles of CH EPR FHIR)
- Update hl7.fhir.uv.extensions to 5.4.1.

Changes for the users of `matchbox-engine`

- The API of `MatchboxEngine` uses the R6 model (`org.hl7.fhir.model.core`, `StructureMap` is
  `org.hl7.fhir.model.fml.StructureMap`), with overloads for the HAPI R5 model (`addCanonicalResource`,
  `createSnapshot`) and `R6Model` to convert between them. `parseMapR6` and `getStructureDefinitionR6` return the R6
  model, `parseMapR5` and `getStructureDefinitionR5` still the HAPI R5 model
- `createSnapshot` adds the snapshot to the StructureDefinition it is given (it returned a new instance).
  `useTxCacheFolder(folder)` and `disableTxCache()` replace `initTxCache(folder)`, which is deprecated

Validation

- Validation is about twice as fast for profiles whose invariants resolve canonical resources, e.g. ch-elm (45 instead
  of 95–102 ms per validation in the load test): each engine keeps the last 100 resources it converted for
  `resolve()` (`matchbox.fhir.context.fetchCacheSize`, `0` to keep none)
- New validation parameters `bpWarnings` and `resourceIdRule` ([#589](https://github.com/ahdis/matchbox/issues/589))
- For a profile that no engine knows, `$validate` answers "Validation for profile '...' not supported by this validator
  instance", like the Gazelle API
- The engine for an IG no longer replaces the suppressed warnings and errors of the other engines
  (`matchbox.fhir.context.suppressWarnInfo`, `matchbox.fhir.context.suppressError`)
- The terminology ecosystem of HL7 (`https://ecosystem.hl7.org/tx-reg`, e.g. for the Swiss SNOMED CT edition on
  tx.fhir.ch) is also used with `http://tx.fhir.org`, and not with other terminology servers
- `Bundle/$get-profiles` (and the MCP tool `get-profiles-for-document-bundle`) matches the profiles of a document with
  any of the type and category codings of its Composition
- `$validate`, the Gazelle API and the ITB API share one validation service (`MatchboxValidationService`), so that
  they select the profile, get the engine, validate, count and report in the same way
  ([#702](https://github.com/ahdis/matchbox/issues/702)):
    - ITB API: without the input `profiles`, the first `meta.profile` of the resource is the profile (then the base
      profile of its resource type), as for the type-level `$validate`. If the validation engine is not yet
      initialized, the report is `UNDEFINED` instead of `FAILURE`
    - Gazelle API: the validation duration is recorded in the metrics, and the validation parameters with several
      values are listed with their values in the report metadata
    - Validation statistics (`matchbox.validation.save-statistics`): the validations of the Gazelle API and the ITB
      API are saved as well
    - The duration in the OperationOutcome and in the metrics is the duration of the validation, without the time to
      get or create the validation engine
- The `sessionId` of a validation engine is a digest of its validation parameters instead of their 32-bit hash code,
  which could give two different sets of parameters the same engine. Requests with the same `check-references-to`
  values share an engine (a new engine was created for every request)
- The validation parameter `showMessageIds` of a request is applied (the setting of the server was used)
- The `extensions` setting of the server (`matchbox.fhir.context.extensions`, default `any`) applies to the validation
  engines of all implementation guides, and not only to the engine of the FHIR core package: it was dropped from the
  validation parameters of a request, which then had to send `extensions` itself. `check-references-to` was dropped in
  the same way, and `matchbox.fhir.context.checkReferencesTo` was not read
- An implementation guide of the validation parameter `ig` that is not installed is installed from the package
  registry before the validation (`id#version`), if the server is not read-only (`httpReadOnly`), for `$validate`, the
  ITB API and the HL7 validator API alike ([#702](https://github.com/ahdis/matchbox/issues/702)). This brings back the
  auto-installation of `$validate` for the `ig` parameter; a profile of an implementation guide that is not installed
  doesn't install it. If the implementation guide cannot be installed (read-only server, no exact version, not in the
  registry), the request gets an error instead of a validation without the implementation guide
- Internal terminology server (`[server]/tx`): `CodeSystem/$lookup` answers with HTTP 404 and an
  OperationOutcome (`not-found`), as the server knows nothing about the codes it accepts. The operation failed with
  "HAPI-0436: Resource null is not known" and a warning "Failure during REST processing" in the log of the server,
  for every LOINC and SNOMED CT code of an Observation that the validator of org.hl7.fhir.core 7 looks up
  ([#710](https://github.com/ahdis/matchbox/issues/710))

New APIs

- The validation API of the HL7 validator, as validator.fhir.org has it: `POST [server]/core/validate` with the
  `ValidationRequest` and `ValidationResponse` of org.hl7.fhir.core, so that a client of the HL7 validator can use
  matchbox with only the address changed ([#702](https://github.com/ahdis/matchbox/issues/702)). The implementation
  guides are given as `igs` or `ig`; the same set of implementation guides always gives the same validation engine,
  which is shared with `$validate`. An implementation guide that is not installed is installed from the package
  registry (`id#version`), as the `loadIG` operation of the ITB API does; a read-only server (`httpReadOnly`) installs
  nothing and answers with HTTP 400. Only the parameters that are in
  the request override the validation parameters of the server. An unexpected error is answered with HTTP 500 and an
  error id, the exception is in the log of the server. See the
  [HL7 validator API reference](reference/core-api.md)
- ITB (GITB REST) services for the Interoperability Test Bed (ITB 1.30.0 or later, with `handlerApiType="REST"`):
  the validation service `FHIRValidator` under `[server]/itb/fhir`
  ([#589](https://github.com/ahdis/matchbox/issues/589)) and the processing services `FHIRPathProcessor` under
  `[server]/itb/fhirPath` and `IGManager` under `[server]/itb/igManager`
  ([#681](https://github.com/ahdis/matchbox/issues/681)). They follow the contract of the HL7 validator's ITB
  services (hapifhir/org.hl7.fhir.core#2615), with one deviation: an invalid request (a missing or empty required
  input, an input value that is not valid, an unknown operation) is answered with HTTP 200 and a report with the
  result `FAILURE` that says what is wrong, and not with HTTP 400 and `{"error": ...}`, as ITB only keeps the status
  code of an answer that is not 2xx and the author of the test case would not see the reason. A body that is not JSON
  still gets HTTP 400. An internal error (HTTP 500) has an error id instead of the message of the exception, which is
  in the log of the server. See the [ITB API reference](reference/itb-api.md#invalid-requests)
- `onlyOneEngine` mode: searching ValueSets (`GET [base]/ValueSet`) works again
  ([#663](https://github.com/ahdis/matchbox/issues/663)), and the NamingSystems of the main engine are exposed (`GET
  [base]/NamingSystem`, [#664](https://github.com/ahdis/matchbox/issues/664))
- Loading packages from `http(s)` URLs follows redirects (#75) and supports a package URL allow-list
  (`IPackageUrlAllowListProvider`)

Security

- Docker image: the base image is the latest Java 25 JRE, containing the mitigation of CVE-2026-114938 ("Java4Shell")
  and CVE-2026-109518 (`apt`).
- Docker image: `libpam` 1.5.2-6+deb12u3 of Debian 12 fixes
  [CVE-2025-6020](https://nvd.nist.gov/vuln/detail/cve-2025-6020) (HIGH, local privilege escalation in
  `pam_namespace`), which Trivy reports for the images of 5.0.0-rc6 and before. The image build installs it with the
  Debian security updates (`apt-get upgrade`). matchbox isn't exploitable: the image doesn't enable `pam_namespace`
  and matchbox opens no PAM sessions
- Tomcat 11.0.27 fixes [CVE-2026-65182](https://github.com/ahdis/matchbox/security/code-scanning/529),
  [CVE-2026-65905](https://github.com/ahdis/matchbox/security/code-scanning/530) and
  [CVE-2026-68525](https://github.com/ahdis/matchbox/security/code-scanning/531), Guava 33.7.2 fixes CVE-2026-102554
  (`graphql-java` is excluded)
- OpenTelemetry 1.68.0 (`opentelemetry-api`, from 1.65.0) with `opentelemetry-spring-boot-starter` 2.34.0 (from
  2.31.1) fixes [CVE-2026-118259](https://github.com/ahdis/matchbox/security/dependabot/444) (quadratic CPU
  consumption in the parsing of the W3C `tracestate` header)
- The release workflow builds the Docker image and scans it with Trivy before the tag and the release are created, a
  HIGH or CRITICAL vulnerability with a fix stops the release
- The published Docker image of the newest release is scanned with Trivy every day (`scheduled_scans.yml`), a HIGH or
  CRITICAL vulnerability with a fix is posted to Zulip
- Software Bill of Materials (SBOM, CycloneDX) of the server in `matchbox.jar`, provided by the Spring Boot actuator
  as `/actuator/sbom/application` and uploaded to the GitHub release (`matchbox-server-<version>.cdx.json`), the
  Docker images have an SBOM attestation, `matchbox-engine` is published with its SBOM
  (`matchbox-engine-<version>-cyclonedx.json`)

Other

- MCP: the tool `list-fhir-profiles-to-validate-for` always failed with HTTP 400 ("does not know how to handle GET
  operation[OperationDefinition]"), it now reads the OperationDefinition of `$validate` instead of searching for it
  ([#686](https://github.com/ahdis/matchbox/issues/686))
- Documentation: reorganized according to the [Diátaxis](https://diataxis.fr) framework into tutorials, how-to
  guides, reference and explanation. The existing pages were split and moved (the old addresses redirect to the new
  ones, with `mkdocs-redirects`), and new tutorials and how-to guides were added.
- Documentation: how to provide implementation guides from files (`file:` URLs in `hapi.fhir.implementationguides`, in
  Docker with a volume, dependencies, reinstalling a package with the same version) and how to build an own docker
  image with preinstalled packages ([#643](https://github.com/ahdis/matchbox/issues/643))
- Frontend: Angular 22.2.3 and angular-eslint 22.6.0, `source-map-js` 1.2.2 (Dependabot alerts
  [#418](https://github.com/ahdis/matchbox/security/dependabot/418),
  [#419](https://github.com/ahdis/matchbox/security/dependabot/419) and
  [#421](https://github.com/ahdis/matchbox/security/dependabot/421), all development dependencies)
- The duplicate `opentelemetry-spring-boot-starter` entry in the `dependencyManagement` of the root `pom.xml` is
  removed, the Maven version of the GitHub runners rejects it
- The workflows don't use `.github/maven-settings.xml` and the permission `packages: read` anymore
- `main` is matchbox 5 and the only development branch: the branch `matchbox_v5` was merged into it, the workflows
  don't run for `matchbox_v5` anymore and the release workflow no longer handles release candidates (`X.Y.Z-rcN`)
- MCP: the tool `list-fhir-igs` had an inverted logic for the `includeVersions` parameter, and the MCP
  searches (`list-fhir-igs`, `search-fhir-resources`) ignored their search parameters, as they were not in the query
  string of the request
  ([#684](https://github.com/ahdis/matchbox/issues/684)). Its test `MatchboxApiR4Test.mcpListFhirIgs` compares the
  number of IGs with the number before the test instead of a fixed number, which failed on `main`
- Update hl7.terminology to 7.5.0 ([#701](https://github.com/ahdis/matchbox/pull/701)).
- Tests: the test IG `matchbox.health.test.ig.r4` 0.3.2 depends on the latest `hl7.terminology.r4#7.5.0` and
  `hl7.fhir.uv.extensions.r4#5.4.1`, the versions that are bundled. With 0.3.1 the test server downloaded
  `hl7.terminology.r4#7.4.0`, and since the update of the extensions to 5.4.1 also `hl7.fhir.uv.extensions.r4#5.3.0`
  with its dependencies, from the registry ([#701](https://github.com/ahdis/matchbox/pull/701))
- MCP: the tools `conditional-update-fhir-resource` and `conditional-patch-fhir-resource` failed without an `id` and
  ignored their `query`, the `headers` of the tools (e.g. `If-None-Exist`, `If-Match`) were ignored, the patch tools
  rejected their `resource` and `search-fhir-resources` ignored its `query` string

2026/11/18 Release 5.0.0-rc6

Includes the changes of 5.0.0-rc5, 5.0.0-rc4, 5.0.0-rc3, 5.0.0-rc2 and 5.0.0-rc1, see below.

- Docker image: start the JVM with `-XX:-UseBASE64Intrinsics`, the mitigation of CVE-2026-114938 ("Java4Shell", a heap
  overflow in the hardware-accelerated Base64 decoder of the JDK on x86-64 processors with AVX-512 VBMI), until the JDK
  of the base image is fixed. The option is set in the entrypoint, so it also applies when `JDK_JAVA_OPTIONS` is
  replaced. Containers of an older image get the same with the environment variable
  `JAVA_TOOL_OPTIONS=-XX:-UseBASE64Intrinsics`
- ci: Trivy doesn't search the registry for SBOM attestations of the image anymore, Docker Hub refuses the request for
  the image built in the workflow and the scan failed

2026/11/16 Release 5.0.0-rc5

Includes the changes of 5.0.0-rc4, 5.0.0-rc3, 5.0.0-rc2 and 5.0.0-rc1, see below.

- Add the ITB (GITB REST) processing services `FHIRPathProcessor` under `[server]/itb/fhirPath` (operation `evaluate`:
  evaluates a FHIRPath expression on a FHIR resource) and `IGManager` under `[server]/itb/igManager` (operation
  `loadIG`: confirms an installed package, or installs it from the package registry unless the server is
  `httpReadOnly`), with `GET getModuleDefinition`, `POST process`, `POST beginTransaction` and `POST endTransaction`.
  They follow the contract of the HL7 validator's ITB services (hapifhir/org.hl7.fhir.core#2615), so test suites
  written for it, as the EU Health Data API tests, can call matchbox
  ([#681](https://github.com/ahdis/matchbox/issues/681))

2026/11/15 Release 5.0.0-rc4

Includes the changes of 5.0.0-rc3, 5.0.0-rc2 and 5.0.0-rc1, see below.

- Add the ITB (GITB REST) validation service `FHIRValidator` under `[server]/itb/fhir`, so the Interoperability Test Bed
  (ITB 1.30.0 or later, with `handlerApiType="REST"`) can validate FHIR resources with matchbox: `GET
  getModuleDefinition` and `POST validate`, which returns a TAR report. It follows the contract of the HL7 validator's
  ITB services (hapifhir/org.hl7.fhir.core#2615). The types of the GITB REST API come from
  `eu.europa.ec.itb:gitb-types-model` 1.30.3 ([#589](https://github.com/ahdis/matchbox/issues/589))
- Add the validation parameters `bpWarnings` and `resourceIdRule`
  ([#589](https://github.com/ahdis/matchbox/issues/589))
- `$validate`, the Gazelle API and the ITB API share their validation logic (`ValidationHelper`). For a profile that
  no engine knows, `$validate` now answers "Validation for profile '...' not supported by this validator instance",
  like the Gazelle API ([#589](https://github.com/ahdis/matchbox/issues/589))
- Upgrade to FHIR Core [7.0.5](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.5) (from 7.0.2, see
  also [7.0.3](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.3) and
  [7.0.4](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.4)), e.g. terminology content of both
  `hl7.terminology` and a core package (a reference that names a core version gets it), global and only one version
  of a CodeSystem supplement, reserved code spaces, `-level` applied to all messages, whitespace-only values,
  `conformsTo()` with an implementation guide and the FHIRPath document functions, `contentReferenceProfile` and
  reslicing in snapshot generation, the invariants of an expanded `contentReference` (`Composition.section.section`).
  The matchbox patches were merged with a three-way merge, `StructureMap.StructureMapModelMode` of the R6 model is now
  `StructureMapModelModeVS`
- Upgrade to FHIR Core [7.0.6](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.6)
  [#677](https://github.com/ahdis/matchbox/issues/677), e.g. new checks: an empty JSON array of a primitive element,
  a coding without a version for a code system with `versionNeeded`, Observations that don't fit the properties of
  their LOINC code (units, time aspect, scale), SNOMED CT codes that don't fit where they are used (an error for a
  medication code that isn't a medication), refuted negations (Condition, AllergyIntolerance); terminology: an
  unknown code system is asked for once per run, `$subsumes` answers are cached, recovery when the terminology server
  lost its cache, the ecosystem only sends requests to servers known to support the code system, LOINC answer list
  value sets are sent by their implicit url, the language of a value set no longer leaks to the next validation.
  The matchbox patches were merged with a three-way merge, `parseAndClose(InputStream)` of the R4B, R5 and R6
  parsers is removed (not used by matchbox or HAPI FHIR, there is a new `parseFile`)
- Without a terminology server, inferring the system of a code from a value set failed since FHIR Core 7.0.5 when
  the value set includes a code system that isn't known, also if the include lists its codes, e.g. the UCUM units of
  `http://hl7.org/fhir/ValueSet/units-of-time` (`Timing.repeat.periodUnit`): such an include is used again (matchbox
  patch of `ValueSetValidator`)
- The terminology ecosystem (tx-reg, which routes the requests for a code system to the server that knows it, e.g.
  the Swiss SNOMED CT edition to tx.fhir.ch) is only used with `https://tx.fhir.org` since FHIR Core 7.0.4: with the
  `http://tx.fhir.org` of the matchbox configurations, codes of the Swiss SNOMED CT edition failed. matchbox uses the
  HL7 ecosystem (`https://ecosystem.hl7.org/tx-reg`) for `http://tx.fhir.org` too, and none for other terminology
  servers (`MatchboxEngine.getTxEcosystem`)

2026/11/06 Release 5.0.0-rc3

Includes the changes of 5.0.0-rc2 and 5.0.0-rc1, see below.

- Docker image rebuilt to fix CVE-2026-109518 (HIGH) in `apt` and `libapt-pkg6.0` of the Debian 12 base image
  (fixed in apt 2.6.2), found by the scheduled Trivy scan of `matchbox:v5.0.0-rc2`
- Release workflow: builds the Docker image and scans it with Trivy before the tag and the release are created, a
  HIGH or CRITICAL vulnerability with a fix stops the release before anything is published

2026/10/29 Release 5.0.0-rc2

Includes the changes of 5.0.0-rc1, see below.

- JMeter runbook: ch-elm 1.15.6 on the published `matchbox:v4.1.21` and `v5.0.0-rc1` images, 5.0.0-rc1 validates 2.1×
  faster (median 43–44 vs 90–91 ms) with the same OperationOutcome; how to pull the images without credentials, see
  `jmeter/claude-jmeter-check.md`
- Searching ValueSets (`GET [base]/ValueSet`) in the `onlyOneEngine` mode failed with "This context is configured to
  not allow Iterating ValueSet resources due to performance concerns"
  ([#663](https://github.com/ahdis/matchbox/issues/663)). The search of conformance resources in this mode now loads
  only the resources of the requested page (sorted by URL and version) instead of all resources of the type
- The `onlyOneEngine` mode exposes the NamingSystems of the main engine (`GET [base]/NamingSystem`), e.g. to debug the
  OID to URI mapping of `http://hl7.org/fhir/ConceptMap/special-oid2uri` in transformations
  ([#664](https://github.com/ahdis/matchbox/issues/664))
- Upgrade Guava to 33.7.2 to fix CVE-2026-102554 (HAPI FHIR brought 33.2.1 into `matchbox-server`, FHIR Core 32.0.1
  into `matchbox-engine`), the version is now set in the root `pom.xml`. `graphql-java` is excluded, it shades Guava
  32.1.2 and GraphQL isn't enabled in matchbox. The nullness annotations of `checker-qual`, which Guava doesn't bring
  in anymore since 33.4.5, are replaced by `jakarta.annotation` (#669). Thanks @reva!
- Security checks: Trivy no longer searches Rekor (sigstore) for SBOM attestations of the Docker image (#657). The
  Maven dependencies are downloaded once (with the HAPI FHIR build from GitHub Packages) and shared with the CodeQL and
  Trivy jobs, Trivy reads the dependencies from this local Maven repository, uses the `mirror.gcr.io` databases and
  prints its results to the action log (#661)

2026/10/20 Release 5.0.0-rc1

- Validation is about twice as fast for profiles whose invariants resolve canonical resources, e.g. the ConceptMaps
  of ch-elm (`'http://fhir.ch/ig/ch-elm/ConceptMap/…'.resolve()`): `MatchboxEngine` keeps the resources it converted
  to the element model for `resolve()` instead of converting them on every call (ch-elm: 14 times per validation,
  45% of the CPU time), the suppressed warning patterns are compiled once and matched without a parallel stream, and
  the OID registry is loaded once instead of for every validation. The ch-elm load test (`jmeter/memory.jmx`) takes
  45 instead of 95–102 ms per validation (median). A validation fetches each URL that FHIRPath expressions resolve
  once (through the fetch cache of the validation, as references already were); each engine keeps the last 100
  converted resources (`matchbox.fhir.context.fetchCacheSize`, `0` to keep none)
- Upgrade to Spring Boot 4.0.8 and Spring Framework 7.0.9 to fix `spring-webmvc`
  [CVE-2026-47884](https://github.com/ahdis/matchbox/security/dependabot/420), with Hibernate ORM 7.2, Jakarta EE 11
  and JUnit 6. HAPI FHIR is a build of [hapifhir/hapi-fhir#8189](https://github.com/hapifhir/hapi-fhir/pull/8189)
  (Spring Boot 4 support) until it is released, published as `8.13.15-pr8189-1` to the
  [GitHub Packages](https://github.com/orgs/ahdis/packages?repo_name=matchbox) of matchbox: building matchbox needs a
  GitHub token with `read:packages` in the Maven settings (server `github`). The overridden HAPI classes (`JpaConfig`,
  `TermReadSvcImpl`, `JpaPackageCache`, `PackageLoaderSvc`) were updated to it, the `JsonParser` override was removed
  (#625 is fixed in HAPI)
- While HAPI FHIR is such a build, `matchbox-engine` isn't published to Maven Central (its users couldn't resolve
  HAPI FHIR): the release workflow only starts the Maven Central workflow with a released HAPI FHIR version (`X.Y.Z`)
- Matchbox runs on Tomcat instead of Undertow (Spring Boot 4 dropped the support for Undertow). The
  `server.undertow.max-http-post-size` setting isn't needed anymore, Tomcat doesn't limit the size of FHIR request
  bodies
- Upgrade Tomcat from 11.0.24 to 11.0.27 to fix the authentication and security constraint bypasses
  [CVE-2026-65182](https://github.com/ahdis/matchbox/security/code-scanning/529),
  [CVE-2026-65905](https://github.com/ahdis/matchbox/security/code-scanning/530) and
  [CVE-2026-68525](https://github.com/ahdis/matchbox/security/code-scanning/531)
- Loading packages from `http(s)` URLs follows redirects with the redirect handling of HAPI FHIR (#75), which also
  supports a package URL allow-list (`IPackageUrlAllowListProvider`, all URLs are allowed by default). Without an
  allow-list HAPI FHIR would disable the SSRF protection of the core library for the whole JVM: matchbox keeps it as
  configured with `matchbox.fhir.context.ssrfProtectionEnabled`
- The Gazelle validation API uses the Jackson 3 mapper of Spring Boot
- Upgrade org.hl7.fhir.core from 6.10.4 to [7.0.1](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.1):
  the validator, the FHIR mapping language and the worker context are based on the versionless R6 modules
  (`org.hl7.fhir.model`, `org.hl7.fhir.services`, `org.hl7.fhir.standalone`) instead of `org.hl7.fhir.r5`. The
  matchbox patches of the r5 classes are applied to their R6 counterparts (see `updatehapi.sh`), the ones fixed in
  7.0.1 were dropped (#538 copy of the master definitions and packages, #609, #618 memory-only terminology cache, the
  `name[x]` and xhtml handling of `Element.setProperty`). The API of `MatchboxEngine` uses the R6 model
  (`org.hl7.fhir.model.core`, `StructureMap` is `org.hl7.fhir.model.fml.StructureMap`), with overloads for the HAPI R5
  model (`addCanonicalResource`, `createSnapshot`) and `R6Model` to convert between them. `parseMapR6` and
  `getStructureDefinitionR6` return the R6 model, `parseMapR5` and `getStructureDefinitionR5` still the HAPI R5
  model. `createSnapshot` adds the snapshot to the StructureDefinition it is given for the HAPI R4 and R5 models too
  (it returned a new instance). `useTxCacheFolder(folder)` and `disableTxCache()` replace `initTxCache(folder)`,
  which is deprecated: the terminology cache of a context is in memory before. HAPI FHIR is still built
  with org.hl7.fhir.core 6: matchbox overrides `HapiWorkerContext` (DSTU3, R4, R4B, R5) and
  `WorkerContextValidationSupportAdapter`, because `ILoggingService` moved to `org.hl7.fhir.utilities.logging`
- Upgrade org.hl7.fhir.core to [7.0.2](https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/7.0.2)
  (performance improvements, snapshot generation and FHIRPath fixes, the Bundle and ConceptMap renderer fixes
  contributed by matchbox). The matchbox patches were merged with the changes of 7.0.2, the copy of the resource
  indexes per type of a worker context (#608) was dropped: 7.0.2 copies `allResourcesById` and `allResourcesByUrl`
  itself. The `TermReadSvcImpl` override is adapted to the version convertors, which no longer track the conversion
  path. A scan of the HAPI FHIR jars found no references to classes or members that 7.0.2 removed
- A `MatchboxEngine` created from another one shared its suppressed warning/information patterns with it: the engine
  for an IG cleared and replaced the suppressed warnings of all engines (`matchbox.fhir.context.suppressWarnInfo`), it
  now has its own copy. Creating the engine for an IG also cleared the suppressed errors of the main engine
  (`matchbox.fhir.context.suppressError`)
- `HttpRequestWrapper` converts the resources of a search result without a parallel stream (ForkJoinPool overhead)
- `Bundle/$get-profiles` (and the MCP tool `get-profiles-for-document-bundle`) matches the profiles of a document
  with any of the type codings of its Composition, not only the first one, and with any of the codings of its
  categories (a profile without a fixed category matches any categories, or none). A fixed category is only used
  if it's mandatory (`Composition.category` and, for a fixed Coding, `Composition.category.coding` with a minimum
  of 1): a profile with an optional fixed category also matches documents without a category

2026/10/05 Release 4.1.21

- Upgrade `piscina` (used by `@angular/build` of the frontend build) to 5.3.2 with an npm override to fix
  [GHSA-67c8-pqhq-4rmx](https://github.com/advisories/GHSA-67c8-pqhq-4rmx) (prototype pollution of the
  `ThreadPool` options allows code execution via `execArgv`, `loadBalancer` or `env`), a build-time dependency only

2026/10/02 Release 4.1.20

- Type-level `$validate` for all resource types, e.g. `POST [base]/DocumentReference/$validate` or
  `[base]/Bundle/$validate` ([#629](https://github.com/ahdis/matchbox/issues/629)), for clients that validate against
  a FHIR server like Smart Forms. The body is the resource or a `Parameters` with a `resource` parameter of the type
  in the URL (JSON and XML; a JSON resource is cut out of the envelope as it was sent, without a HAPI round trip). The
  profile is optional: `profile` query parameter, `profile` parameter of the envelope, `meta.profile` (the first one,
  an `information` issue lists the other ones), then the base definition of the type. It's the same operation for
  every type and FHIR version (R4, R4B, R5): `MatchboxRestfulServer` routes the type level to the system-level
  `$validate`, which is unchanged (the `profile` is required and a `Parameters` is validated as the resource). The
  OperationDefinition of `$validate` states `type = true` for `Resource`
- UCUM codes in a core value set were rejected with a terminology server since 4.1.18, e.g. `Timing.repeat.periodUnit`
  `h`: "The value provided ('h') was not found in the value set 'UnitsOfTime' (...) A definition for CodeSystem
  'http://unitsofmeasure.org' version '3.0.1' could not be found" ([#627](https://github.com/ahdis/matchbox/issues/627)).
  The lazily loaded CodeSystems and ValueSets of the core package (#599) are pinned to the core versions when they're
  parsed, but were pinned to any loaded package: the `units-of-time` include to `http://unitsofmeasure.org|3.0.1`, the
  not-present UCUM CodeSystem of `hl7.fhir.uv.xver-r5.r4` (and `hl7.terminology.r4` up to 6.x), which the terminology
  server doesn't know (UCUM 2.2). They're now only pinned to the core package, like core's `CoreVersionPinner`
- Upgrade Jackson 2 (`com.fasterxml.jackson.core`) to 2.22.3 and Jackson 3 (`tools.jackson.core`) to 3.2.3 to fix
  the `jackson-databind` vulnerabilities [GHSA-cxp5-3px4-pw24](https://github.com/advisories/GHSA-cxp5-3px4-pw24)
  (quadratic forward-reference completion) and [GHSA-wv8q-qhhj-9h54](https://github.com/advisories/GHSA-wv8q-qhhj-9h54)
  (retains every unknown raw type ID)
- Packages with a contained `Bundle`, `Parameters` or `Binary` that has an extension on a root-level primitive (e.g.
  SDC `$extract` templates with `templateExtractValue` on `Bundle.timestamp`, as in the CH EKM Questionnaires) could
  not be installed, and the server didn't start if the IG was configured
  ([#625](https://github.com/ahdis/matchbox/issues/625)). matchbox carries the HAPI parser fixes
  [hapifhir/hapi-fhir#8260](https://github.com/hapifhir/hapi-fhir/pull/8260) (NPE when encoding, not merged yet) and
  [hapifhir/hapi-fhir#8371](https://github.com/hapifhir/hapi-fhir/pull/8371) (extensions on a repeating primitive
  without a value, e.g. `_line` without `line`, were dropped when parsing JSON, HAPI 8.14.0) in patched copies of
  `BaseParser` and `JsonParser`
- Additional JMeter testing: release comparison for ch-elm and with-preload, and a test plan with all Swiss IGs
  (`jmeter/ch-elm-release-comparison.md`, `jmeter/swiss-igs.md`)

2026/09/30 Release 4.1.19

- Release: the frontend version in `package.json` is the release version again (was 4.1.8); the release procedure
  moved from the README and `CLAUDE.md` to the Claude Code skill `.claude/skills/release/SKILL.md`, which is now
  tracked in git (`.gitignore`)
- Frontend: update the transitive development dependencies `brace-expansion` 5.0.12
  ([GHSA-q2hr-2g5m-vwhr](https://github.com/advisories/GHSA-q2hr-2g5m-vwhr)), `ip-address` 10.7.2
  ([GHSA-j6r3-76f7-8jcv](https://github.com/advisories/GHSA-j6r3-76f7-8jcv)) and `fast-uri` 3.1.8
  ([GHSA-hrr3-gc8f-f4qj](https://github.com/advisories/GHSA-hrr3-gc8f-f4qj)) in `package-lock.json`
- FML parsing ([#618](https://github.com/ahdis/matchbox/issues/618)): `MatchboxEngine.parseMapR5()` parsed with a
  static R5 worker context that kept the R5 core package (R4 servers) or the context of the first R5 engine that parsed,
  with its IG, for the lifetime of the JVM. Parsing only uses the context to parse the FHIRPath expressions, which
  doesn't need any definitions, so it now uses an empty R5 context. It and the `nullEngine` template use an in-memory
  terminology cache instead of reading the core validator's default terminology cache folder
  (`[tmp]/default-tx-cache`) into memory. Used memory after GC for the two static contexts: 391 MB (with an 87 MB
  default terminology cache folder) → 11 MB (including the classes loaded by the static initializer). The default
  terminology cache of a worker context is created when it's first used instead of in a field initializer: every
  context, also each copy for an engine, read the whole folder into memory, and a copy then replaced it with the cache
  of the original. Contexts keep the same cache as before; copying a context with an 87 MB default folder 250 → 30 ms
- R5 server (`fhir_version: R5`): HAPI's R5 `DefaultProfileValidationSupport` is no longer created at startup. It
  loaded the complete R5 core, extensions and terminology packages (7027 resources, about 500 MB, 3–4 s) into a static
  map for the lifetime of the JVM, although matchbox validates with its own engine. `LazyDefaultProfileValidationSupport`
  replaces it in the JPA validation support chain, in the FHIRPath engine of the search parameter extractor and in the
  cached R5 `FhirContext`, and only creates it when a StructureDefinition, ValueSet or CodeSystem is requested. For the
  search parameter registry it reads only the SearchParameters of the core package, like HAPI (the same 1243
  SearchParameters). `myInstanceValidator` is created with the validation support chain instead of the `FhirContext`.
  `MatchboxApiR5Test`: used memory after GC 973 → 518 MB, 21 → 18 s
- Requests no longer wait for the creation of the engines of other IGs: `MatchboxEngineSupport.getMatchboxEngine()` was
  `synchronized`, now the requests hold a read lock and only the requests for an engine that is being created wait
  for it; the main engine (startup, `$load-all`, `reload`), the uninstall of a package and the `onlyOneEngine` mode
  take the write lock. Engines that are created at the same time load a shared package only once. The IG of a
  `profile` that isn't in the main engine (also "not found") is cached instead of being looked up in the database on
  every request, until a package version is installed or uninstalled. `matchbox-server/with-preload` (12 IGs): an R4
  core validation while the engines of the IGs are created takes at most 0.2–0.3 s instead of up to 8 s, first
  validation per IG max 12 → 9 s; with 2 ms of latency to PostgreSQL, a `$validate` with `profile` alone by 4 parallel
  clients 55 → 17 ms, as fast as with `ig`. New metric `matchbox.engines.creating.number`. JMeter: `preload_engines.sh`
  can reuse the installed database (`DB_TEMPLATE=1`), add latency to PostgreSQL (`LATENCY=2ms`), and measures the
  requests for an existing engine during engine creation (`probe.py`) and the IG lookup of a profile
  (`profile_lookup.py`), see `jmeter/claude-jmeter-check.md` (#616)
- The narrative of the package resources is no longer parsed, only to be dropped afterwards (#566): the server
  (`PackageResourceParser`) and the engine (matchbox patch of core's `BaseLoaderR5` and version loaders, option
  `skipNarrative`, to be contributed upstream) remove it from the JSON before parsing, and parse the JSON with Gson
  instead of R4's `JsonTrackingParser`. The parsed resources are the same apart from the narrative (checked on 25,297
  resources of the core, terminology, extensions and IG packages). `matchbox-server/with-preload` (12 IGs): startup
  27–28 → 24–26 s, engine creation 20–22 → 15–17 s for the 12 engines, ch-atc 8.6–9.2 → 6.1–6.4 s; ch-elm engine
  8.7–9.2 → 7.4–7.8 s; main R4 engine 4.6 → 3.6 s, see `jmeter/claude-jmeter-check.md` (#614)
- Package resources whose file name ends with `template.json` are loaded again, e.g. the SDC template extraction
  profile `sdc-questionnaire-extr-template` of `hl7.fhir.uv.sdc#4.0.0`: the server parsed the package resources with
  core's `IgLoader.loadResourceByVersion()`, which rejects these file names ("Unsupported format"), now with the parser
  of the package's FHIR version (`PackageResourceParser`). The examples package of a FHIR version (e.g.
  `hl7.fhir.r4.examples`, a dependency of SDC) is skipped as a dependency instead of logging "Package not found", like
  `MatchboxEngine.loadPackage()` does (#610)
- Faster creation of the validation engine of an IG whose packages other engines have already loaded: the name,
  version and dependencies of the installed packages are kept in memory, so the package archive is no longer read from
  the database and unpacked for every package and dependency, and a package that isn't loaded yet is read once instead
  of twice. With the next change, `matchbox-server/with-preload` (12 IGs): engine creation median 3.3–3.5 → 0.6–0.7 s,
  57–59 → 20–22 s for the 12 engines, first validation per IG median 16 → 3 s, the same on H2 and PostgreSQL (#609)
- Registering the resources of a `hl7.terminology` package no longer gets slower with each further version of it in
  the context: `CanonicalResourceManager.see()` looked through all resources of the type for a resource of the core
  package with the same URL, now it only looks at those with the URL (port of the core fix `3b4427401`). A version of
  `hl7.terminology.r4` is registered in about 0.4 s instead of 1.6–2.0 s (#609)
- Updating a ci-build (or localhost) package of an installed version, e.g. through the GUI, replaces the package in the
  database; now the cached engines with the package and its shared resources are dropped too, like when the package
  is uninstalled, so that the new content is used (#609)
- JMeter: add `preload_engines.sh` and `engine_creation.py` to measure the engine creation with
  `matchbox-server/with-preload` on H2 and PostgreSQL, see `jmeter/claude-jmeter-check.md` (#609)
- Add a manual workflow (`Create a release`) that creates the tag and the GitHub release of the version in the POM with
  the notes from the changelog, and starts the Docker and Maven Central workflows
- Tests: replace the fixed 10 s "give the server some time to start up" sleep of the server integration tests with a
  readiness check (`ServerStartup`) that waits for the validation engine to be initialized and `/fhir/metadata` to
  answer. The startup, including the loading of the IGs, is already synchronous, so the check passes immediately and
  each test class starts about 10 s earlier
- Make the `initialized` flag of `MatchboxEngineSupport` volatile, as it's polled by request threads
- The engines of the IGs no longer share their resources with the main engine and with each other: the copy of the
  context (`BaseWorkerContext.copy()`) shared the resource index per type and the OID index, so the resources of an IG
  were also found by the untyped lookups of the other engines, and the validation results of the main engine depended
  on the IG engines created since the start of the server (#608)
- Tests: add the Matchbox test IG (`matchbox.health.test.ig.r4`) to the test resources of matchbox-engine, and document
  it
- Docker `with-postgres` and `with-preload`: use HAPI's `HapiFhirPostgresDialect` instead of Hibernate's
  `PostgreSQLDialect`, so that Hibernate doesn't create check constraints with the values of enum columns in a new
  database (24 of them), which newer HAPI FHIR versions that add values would violate (#605)
- HAPI FHIR services now use the dialect set in `hibernate.dialect` (e.g. `HapiFhirPostgresDialect`, `HapiFhirH2Dialect`)
  instead of the one Hibernate derives from the database, so the database schema check is no longer skipped (port of
  `JpaHibernatePropertiesProvider` from the hapi-fhir-jpaserver-starter) (#605)
- Docker `with-postgres` and `with-preload`: pin PostgreSQL to 18 and mount the data directory at `/var/lib/postgresql`;
  `postgres:latest` (18) refused to start with the mount at `/var/lib/postgresql/data`. A data directory of an earlier
  PostgreSQL version needs to be upgraded, see the Docker documentation. `with-postgres` also didn't mount its
  configuration, so Matchbox started with H2, and the export and import commands in the Docker documentation used a
  wrong service name (#605)
- Upgrade Jackson 3 (`tools.jackson.core:jackson-databind`) to 3.2.2 to fix CVE-2026-68497, CVE-2026-19032 and
  CVE-2026-83557
- Frontend: override `csv-parse` to 7.x (CVE-2026-85063); it's a declared but unused dependency of
  `@lhncbc/ucum-lhc`, which still requires 4.x
- Documentation: upgrade `mkdocs-material` to 9.7.7 (CVE-2026-73295)
- Tests: the matchbox-server test suite no longer keeps the contexts of the finished Spring test classes. Spring
  Boot's static `OnAvailableEndpointCondition` cache kept them softly reachable, so the JVM grew the heap instead of
  clearing them (surefire now runs with `-XX:SoftRefLRUPolicyMSPerMB=0`), and JUnit kept the instance of the first
  `PER_CLASS` test class, with its `MatchboxEngineSupport`, until the end of the run (the Spring tests now release
  their autowired fields in `@AfterAll`). Used memory after GC at `MbInstalledStructureDefinitionIsCurrentTest`
  4006 → 1523 MB, heap 13.8 → 5.3 GB

2026/09/26 Release 4.1.18

- Docker: size the heap relative to the memory limit of the container (`-XX:MaxRAMPercentage=70` instead of `-Xmx12g`
  in the default `JDK_JAVA_OPTIONS`); a memory limit of 4 GB is enough for a typical setup of implementation guides
  (measured with the 12 IGs of `with-preload`: about 1.3 GB of live heap) (#599)
- Docker: enable the string deduplication of the garbage collector (`-XX:+UseStringDeduplication`) by default; it
  reduces the heap used by the ch-elm validation engine by about 15% at no measurable cost in validation time (#597)
- Don't keep the whole content of a package in memory for the few binaries of its `other` folder: this kept e.g. all
  files of `hl7.fhir.uv.xver-r5.r4` and `hl7.fhir.r4.core` (about 210 MB) on the heap of the main engine (#597)
- Load the terminology resources (CodeSystem, ValueSet, NamingSystem, ConceptMap) of the implementation guide packages
  and their dependencies lazily: they're registered with the metadata of the package index and parsed when they're
  first used, like the core validator does. For the ch-elm implementation guide, which pulls in 7 versions of
  `hl7.terminology.r4`, the engine keeps about 225 MB less heap and is created about 6 s faster (#599)
- Load the terminology resources of the FHIR core package and of the packages from the classpath (hl7.terminology,
  extensions, xver, CDA) lazily too; the core terminology resources are pinned to the core versions when they're
  parsed. Another 105 MB less heap and 4–6 s faster startup (#599)
- Don't make HAPI parse and keep all StructureDefinitions of the FHIR core (about 40 MB for R4) for the FHIRPath engine of
  the JPA search parameter extractors, which only uses them for its static type analysis (#599)
- Don't load a package again when a dependency with a wildcard version (e.g. `ch.fhir.ig.ch-term#3.3.x`) resolves to an
  already loaded version (#599)
- Share the conformance resources of a package between the validation engines of several IGs that depend on it: an
  engine registers the resources that another engine has loaded instead of loading and parsing the package again. The
  cache keeps them only as long as an engine that uses them is alive. With ch-core and ch-epr-fhir, the resources that
  were loaded in both engines (53 MB) exist once (#599)
- Update the `with-preload` sample configuration to the latest released versions of its IGs (`ihe.iti.mhd` and
  `ihe.iti.pixm` replace `ihe.mhd.fhir` and `IHE.ITI.PIXm`, `ch.fhir.ig.ch-epr-fhir` replaces `ch.fhir.ig.ch-epr-mhealth`)
- Fix the `with-ch` sample configuration, which didn't start since 4.1.12: its local terminology server is reached over
  http, so it needs `matchbox.fhir.context.ssrfProtectionEnabled: false`
- Add a JMeter test with several IGs (`jmeter/multi-ig.jmx`) to check which packages the validation engines share (#599)
- Add a JMeter runbook with the memory and validation time of the ch-elm images from 1.13.1 to 1.15.2
  (`jmeter/claude-jmeter-check.md`)
- Docker: the JVM options can be configured with the `JDK_JAVA_OPTIONS` environment variable, which defaults to
  `-Xmx12g -XX:+ExitOnOutOfMemoryError` (#594)
- Docker: exit on the first `OutOfMemoryError` (`-XX:+ExitOnOutOfMemoryError`) instead of continuing in an undefined
  state while the health check still reports UP, so that the container gets restarted (#457)
- Docker: use the exec form of the entrypoint, so that matchbox receives the stop signal and shuts down gracefully;
  arguments given to the container are now passed to matchbox as Spring Boot arguments instead of being ignored (#594).
  Thanks @reva!
- Fix the Gazelle Validation Service API reporting `PASSED` when nothing could be validated (unknown profile, engine
  not initialized, engine creation failure): the result is now `UNDEFINED` (#590)
- Gazelle Validation Service API: reject a request without `validationProfileId` or inputs with a 400 instead of a 500,
  and answer a request arriving while the engine is not yet initialized with a retryable 503 (#590)
- Gazelle Validation Service API: send an `ETag` on the profile list (v1 and v2) and answer `If-None-Match` with a
  `304`, so that a client revalidating the list does not transfer it again (#591)

2026/09/21 Release 4.1.17

- GUI: browse the FHIR package registry packages2.fhir.org on the IGs page, filtered by package name, FHIR version and
  publication date, mark the installed packages, and install a selected package version (hidden when the server is in
  httpReadOnly mode) (#583)
- Add the validator version to the validation OperationOutcome, as per the FHIR Tooling Extensions (#581)
- Add proposed profiles in the validator even if a `meta.profile` is present (#335)
- Add information about the proposed profiles in the validator: package ID and version, title, and canonical URL (#355)
- Allow filtering proposed profiles by current version (#355)
- Update to HAPI FHIR 8.12.1

2026/09/14 Release 4.1.16

- Fix starting the MCP server in onlyOneEngine mode
- Fix the FHIR type of the profile in the $get-profiles response

2026/09/11 Release 4.1.15

- Fix reading a conformance resource (StructureMap, StructureDefinition, ...) by the string id it was created with,
  which failed with a 500 because the id was always parsed as a number; an unknown id now returns a 404 (#573)
- Fix debug mode of the $transform operation (#572)
- GUI: ask the engine to analyze Bundle documents for possible validation profiles (#355)
- GUI: fix the XML syntax highlighting
- GUI: fix the XML resource data extraction
- Update to HAPI FHIR 8.12.0
- Fix the MCP server tool declarations
- Fix the resolution of unversioned canonicals in the validation engines copied from the main engine: the copy of
  the context lost the package dependencies and the preference for the core package definitions, so the latest
  version of a resource was used (e.g. the R5 CodeSystem `http://hl7.org/fhir/encounter-status` from
  hl7.fhir.uv.xver-r5.r4 instead of the R4 one), which rejected the code `finished` of `Encounter.status` (#538)
- Update org.hl7.fhir.core to 6.10.4
- Allow matching document Bundle by their Composition type code, without Composition category code (#355)

2026/08/31 Release 4.1.14

- Try to parse the LLM providers' JSON error responses to provide more meaningful error messages (#531)
- Mark logical models as profiles that can be used in validations (#446)
- Fix StructureMap/$list returning empty when using onlyOneEngine mode (#472)
- Make StructureMap/$transform always available, not only on onlyOneEngine mode (#428)
- Fix StructureMap/$transform not reading the `source` parameter from the Parameters body
- Fix the rendering of the StructureMap/$transform operation in the GUI
- Don't copy the suppressedWarnInfos/suppressedErrors from the main engine to the validation engines (#539)
- Allow using an FML file as a map for StructureMap/$transform in the GUI (#560)
- Remove the configuration property `matchbox.fhir.context.analyzeOutcomeWithAI` (#561)
- Remove the configuration property `matchbox.fhir.context.analyzeOutcomeWithAIOnError` (#561)
- Add the configuration property `matchbox.fhir.validation.analyzeErrorsWithLlm` (#561)
- Add the configuration property `matchbox.fhir.mcp.requestAnalysisFromClient` (#561)
- Allow to override `llmProvider` in the validation GUI
- Revert the temporary workaround for "Slicing cannot be evaluated" in `ProfileUtilities.findProfile()` (#487); the canonical version resolution rules are honoured again, as org.hl7.fhir.core 6.10.0 resolves versioned extension canonicals correctly
- Fix national core IGs (`hl7.fhir.fr.core`, `hl7.fhir.us.core`, ...) failing to resolve because they were treated 
  as FHIR core packages and looked up on the classpath (#568). Thanks @achrafachkari!
- Support R4 StructureMaps in $transform (#559)
- Fix support of StructureMaps with pinned-version targets (#431)
- When an ImplementationGuide is uninstalled, evict all cached engines that loaded it (#322)
- Add a `META_VERSION` column to `MB_INSTALLED_STRUCT_DEF`, defaulting to `1`, to allow future data migration
- Add `DOC_COMP_TYPE_CODE` and `DOC_COMP_CAT_CODE` columns to `MB_INSTALLED_STRUCT_DEF`, storing the Composition 
  type and category codes when the current profile is a document Bundle making direct use of that Composition.
- Add the `Bundle/$get-profiles` to infer possible validation profiles for a document Bundle, based on its Composition
  type and category codes (#355)
- Don't keep the narrative of resources loaded in the engine context (#566). Thanks @achrafachkari!
- Add custom metrics
- Update org.hl7.fhir.core to 6.10.3

2026/08/14 Release 4.1.13

- Force Spring Data to 3.5.12 (`spring-data-commons`, `spring-data-jpa`, `spring-data-envers`), which HAPI FHIR still pulls in as 3.3.5, to fix three vulnerabilities in `spring-data-commons`: CVE-2026-41716 (denial of service, attacker-supplied strings are permanently retained as property-lookup cache keys and can exhaust the heap), CVE-2026-41711 and CVE-2026-41721
- Align `spring-core` and `spring-websocket`, which HAPI FHIR pulls in as 6.2.18, with the Spring Framework version already used elsewhere (6.2.19), fixing CVE-2026-41838 in `spring-websocket` and CVE-2026-41848 in `spring-core`
- Force `spring-retry` to 2.0.13, which HAPI FHIR pulls in as 2.0.10, to fix CVE-2026-41710
- Fix the GUI not displaying markdown content (#555)
- Isolate each database write during the migration of `MB_INSTALLED_STRUCT_DEF`

2026/08/11 Release 4.1.12

- Update org.hl7.fhir.core to 6.10.0
- Added the parameter `matchbox.fhir.context.ssrfProtectionEnabled` to control the new HAPI SSRF protection mechanism (Important: if you use a local terminology server you need to put that parameter)
- Update HAPI FHIR to 8.10.1
- Fix the GUI not able to send resources larger than 64 KiB (#542)
- Fix `Ambiguous type id` validation errors: the FHIR core package of another FHIR version (e.g. `hl7.fhir.r5.core#5.0.0` for an R4 validation) is no longer loaded when it is declared as a dependency of an IG, matching the behaviour of the FHIR validator
- Fix requests larger than 2 MiB being rejected by Undertow (`UT000020`): the maximum request body size is now 100 MB, configurable with `server.undertow.max-http-post-size` (#543)
- Update hl7.terminology to 7.3.0 and hl7.fhir.uv.extensions to 5.3.0. Note that 5.3.0 widens the context of some extensions, e.g. `patient-citizenship` is now allowed on `Patient`, `RelatedPerson` and `Person`; validations that expected an `Extension_EXTP_Context_Wrong` error for these extensions will no longer report it
- Fix `java.lang.Error: failed to validate, but no errors` when validating a bundle whose entry slice allows several profiles and that contains a reference to another bundle entry (#543): with `showMessagesFromReferences` (enabled by default in matchbox), warnings and hints from the referenced resource, such as the `dom-6` best practice warning, no longer make the referring resource fail validation
- Optimize listing validatable profiles by caching them to a new database table. It will be automatically created on the first startup after the update.
- Fix copy() aliasing bug in StructureMap transforms (#552) thanks @mrunibe for PR's !
- Upgrade Spring Boot from 3.5.14 to 3.5.16, which brings Micrometer 1.15.12 to fix two DoS vulnerabilities in `micrometer-core` (CVE-2026-40983 via specially crafted gRPC requests, CVE-2026-40984 via specially crafted HTTP requests)
- Fix the unit tests being killed by the OOM killer on the CI runner: the forked test JVMs were allowed to grow to 100% of the machine's memory (`-XX:MaxRAMPercentage`), so the garbage of the already-dirtied Spring test contexts was never reclaimed; the heap is now capped at 70% in both modules, and the Maven processes of the unit and integration test workflows are sized down so they cannot claim the memory the test JVMs need

2026/07/01 Release 4.1.11

- Fix for issue #528: Validation through MCP with AI analysis via Sampling will only get the result of the AI analysis back, not the full OperationOutcome
- Update org.hl7.fhir.core to 6.9.11
- Frontend maintenance: upgrade to Angular 22, replace unmaintained dependencies

2026/06/08 Release 4.1.10

- Validation requests through MCP will no longer invoke a separate LLM for AI analysis. Instead matchbox will give the Operation Outcome together with a prompt back to the MCP client.
- MCP sampling enabled. If client supports sampling, the AI analysis will get performed by the clients LLM.

2026/05/27 Release 4.1.9

- Upgrade Undertow from 2.3.24.Final to 2.4.1.Final to fix DoS via multipart/form-data parsing on HTTP GET requests (CVE-2026-3260). Since Undertow 2.4.0 the servlet and websocket modules were extracted to `io.undertow.ee` (UNDERTOW-2646); we now use `io.undertow.ee:undertow-servlet:1.0.0.Final` and `io.undertow.ee:undertow-websockets:1.0.0.Final` for Jakarta EE 10 compatibility (Spring Framework 6.2).
- Upgrade Spring Framework from 6.2.17 to 6.2.18 to fix DoS via static resource resolution on Windows (CVE-2026-22745)
- Update spring ai to 1.0.7 for CVE-2026-41712 

2026/05/26 Release 4.1.8

- Fix for loading custom SearchParameter -Exception during startup (#520) when matchbox.validation.save-statistics is enabled
- Update frontend dependencies
- Update org.hl7.fhir.core to 6.9.8

2026/05/11 Release 4.1.7

- Force opennlp-tools >= 2.5.9 to fix CVE-2026-40682, CVE-2026-42027, CVE-2026-42440 (transitive via langchain4j)
- Fix Trivy Docker image scan failing due to rekor.sigstore.dev timeout: replace TRIVY_OFFLINE_SCAN with TRIVY_SBOM_SOURCES='' to skip SBOM attestation lookups
- Pin @babel/plugin-transform-modules-systemjs >= 7.29.4 to fix CVE-2026-44728 (arbitrary code generation via malicious input)
- Pin fast-uri >= 3.1.1 to fix CVE-2026-6321 (path traversal via percent-encoded dot segments)

2026/05/07 Release 4.1.6

- Re-add support for the JRE 17 in matchbox-engine (#510)
- Add validation statistics feature (#462)
- Upgrade Spring Boot from 3.5.12 to 3.5.14 to fix predictable temp directory vulnerability (CVE-2026-40973)
- Upgrade Thymeleaf from 3.1.4.RELEASE to 3.1.5.RELEASE to fix improper recognition of unauthorized syntax patterns (CVE-2026-40478)
- Upgrade PostgreSQL JDBC driver from 42.7.10 to 42.7.11 to fix SCRAM-SHA-256 authentication DoS vulnerability (CVE-2026-42198)

2026/04/20 Release 4.1.5

- Apply Debian security patches in the server Docker image (`apt-get upgrade` on base image) to fix HIGH CVEs CVE-2026-33416, CVE-2026-33636 (libpng16-16) and CVE-2026-28390 (openssl/libssl3)

2026/04/17 Release 4.1.4

- Upgrade thymeleaf from 3.1.2.RELEASE to 3.1.4.RELEASE to fix CVE-2026-40478
- Upgrade Angular to 21.2.9, Angular Material/CDK to 21.2.7, angular-eslint to 21.3.1 (fixes vite 7.3.1 vulnerability via transitive update to vite 7.3.2)
- Upgrade lodash and lodash-es to 4.18.x via npm override (fixes CVE-2026-4800 and Dependabot alerts, transitive via karma and mermaid)
- Add FHIRPath test for data-absent-reason with hasValue() checks
- the suppressed warnings and errors are now stored in a Set instead of a List to prevent duplication (#482)

2026/04/01 Release 4.1.3

- increase heap size requirement in Docker container to 12G

2026/04/01 Release 4.1.2

- integrated new xver packages, hl7.fhir.uv.xver#0.1.0 and configure r4 with hl7.fhir.uv.xver-r5.r4 extensions (#502)
- NOTE: xversion fml mapping package does not work anymore with above extensions pack, support had to be dropped 

2026/03/31 Release 4.1.1

- update org.hl7.fhir.core 6.9.4

2026/03/30 Release 4.1.0

- fix ClassCastException in $validate-code when expanding inline ValueSet on R4/R4B servers (#497)
- Upgrade HAPI FHIR from 8.0.0 to 8.8.0, Spring Boot from 3.3.13 to 3.5.12
- Upgrade jackson-core to 2.21.2 to fix async parser DoS vulnerability (GHSA-72hv-8253-57qq)
- Upgrade Angular from 21.1.3 to 21.2.5 to fix XSS vulnerability in i18n attribute bindings (CVE-2026-32635)
- Upgrade Tomcat from 10.1.48 to 10.1.52 to fix input validation vulnerability (CVE-2025-31651)
- Upgrade Spring Boot from 3.5.9 to 3.5.12 to fix actuator authentication bypass (CVE-2025-49470, CVE-2025-49471)
- Fix prototype pollution in flatted (GHSA-v5vr-gp4q-wv4p)
- Fix undici WebSocket parser crash (GHSA-7r4h-r29g-6p4p)
- Add Docker HEALTHCHECK instruction (DS-0026), configurable via HEALTHCHECK_URL env variable
- Bundle next link returns HAPI-0287 error (#489)

2026/03/22 Release 4.0.20

- FHIRPath Slicing cannot be evaluated (#487) temporary workaround


2026/02/12 Release 4.0.19

- fix FML NPE with translate(), cc(), and c() when assigning to polymorphic elements like value[x] or location[x] (#480)
- load internal dependencies (ig-internal-dependency extension) from ImplementationGuide resources (#481)
- update org.hl7.fhir.core 6.9.1

2026/02/12 Release 4.0.18

- fix forwarding of `anyExtensionsAllowed`/`extensionDomains` in the validator (#464)
- update dependencies

2026/01/27 Release 4.0.17

- fixed search params not being included in the call to the server (#453)
- unrestrict transport layer jackson for mcp (#455)
- memory error / security issue (#457)

2026/01/08 Release 4.0.16

- adapt test and map for (#440)
- update org.hl7.fhir.core 6.7.10 (#448)
- support validating CodeableConcept in internal tx (#448)
- FHIR R4 validation error with R5 extension (#424)
- Fix THO loading: Unknown code '26' in the CodeSystem 'http://terminology.hl7.org/CodeSystem/object-role' version '4.0.1' (#452)
- Remove auto install ig's (did not handle -ballot versions)
- Use hl7.terminology#7.0.1 as FHIR Java validator 6.7.10 is doing (#452)

NOTE: Remove in your installation existing classpath entries for hl7.terminology#x.x.x in application.yaml

2025/11/03 Release 4.0.15

- Upgrade Tomcat to fix [CVE-2025-55752](https://github.com/advisories/GHSA-wmwf-9ccg-fff5)
- Update [CDA logical model](matchbox/cda-logical-model/) for ST.r2b (#439](https://github.com/ahdis/matchbox/issues/#439), see example [map](https://github.com/ahdis/matchbox/blob/nmain/matchbox-engine/src/test/resources/cda/cda-it-observation-st-r2b.map)

2025/10/21 Release 4.0.14

- Further MCP Server integration (#398)

2025/10/04 Release 4.0.13

- MCP Server integration (#398)


2025/08/26 Release 4.0.12

- update org.hl7.fhir.core 6.6.5 (#425)
- fix for multithreading issue and increasing terminology logs (#425)
- separating internal terminology server to /tx endpoint

2025/08/12 Release 4.0.11

- update for scanned vulnerabilities

2025/08/07 Release 4.0.10

- update org.hl7.fhir.core 6.6.3 (#415)
- document validation parameters (#407)
- CDANarrative serialization issue (#417)
- add HL7 Terminology (THO) 6.5.0

2025/07/01 Release 4.0.9

- unable to resolve resource with reference (#409)
- disableDefaultResource Fetcher provokes an error (#408)
- update org.hl7.fhir.core 6.5.27 (#411)

2025/06/22 Release 4.0.8

- suppressErrors not taken into account on gazelle interface (#405)

2025/06/18 Release 4.0.7

- fix security issues

2025/06/15 Release 4.0.6

- fix capability statement for production mode (#399)
- allow llm api key to be set over gui (#392)

2025/06/13 Release 4.0.5

- Add MCP Server integration (#398)
- suppress error messages for known issues (#395)
- unknown extensions should not raise an error for validation (IPS) (#394)
- Update org.hl7.fhir.core to 6.5.25
- SuppressError does not catch constraints (#401)

2025/05/13 Release 4.0.4

- integrate with https://fhirpath-lab.com/FhirPath (#390) thx to @brianpos
- Validation Error: http://hl7.org/fhir/StructureDefinition/annotationType (#389)
- hl7.terminology 6.3.0 replace for hl7.terminology 6.2.0 (#384)

2025/05/09 Release 4.0.3

- matchbox validation: fix ai analysis of xml resources (#378)
- Fix error thrown when opening a validation link in the GUI (#379)
- Remove `matchbox.fhir.context.fhirVersion`, use `hapi.fhir.fhir_version` instead (#382)
- API: Matchbox is more respectful of the 'Accept' header (format and FHIR version) (#382)
- Validation GUI: allow locking the profile selection (#385)
- Update org.hl7.fhir.core to 6.5.21

2025/05/01 Release 4.0.2

- matchbox validation: html tags in result (#371)
- matchbox validation: make showMessagesFromReferences default to true (#370)
- matchbox validation: fix exception during ai validation (#375)
- Update org.hl7.fhir.core to 6.5.20

2025/04/15 Release 4.0.1

- Fix handling of UTF-8 content in the validator GUI (#363)
- Update org.hl7.fhir.core to 6.5.18
- Incorporate PR for lookup with liquid templates https://github.com/hapifhir/org.hl7.fhir.core/issues/1942
- Add AI Analyze feature to validator (#350)
- FML: support resolve() for source thx to @mrunibe 
- FML: lexer errors swallowed (#367) thx to @mrunibe

2025/03/19 Release 4.0.0

- Upgrade to HAPI 8.0.0 and FHIR Core 6.5.15, plus various other dependency upgrades
- Hide primitive/complex datatypes and logical models in the validators (#352)
- Fix handling of the hl7.fhir.uv.extensions packages (#343)

2025/03/05 Release 3.9.13

- No more GUI version mismatch (#346)
- Support for bundle option to validate directly a resource within the bundle (#348)
- Automatically validate composition within bundle if profile can be deduced (#348)
- Update org.hl7.fhir.core to 6.5.9

2025/02/05 Release 3.9.12

- Update org.hl7.fhir.core to 6.5.7 
- Update hl7.terminology.r4 to 6.2.0 (note you need to update your application.yaml) (#339)
- Validation GUI: handle non-200 responses that contain an OperationOutcome (#326)
- Set the right PostgreSQL dialect in Hibernate configuration (#321)
- Customize the NpmPackageVersionResourceEntities before saving them for the first time (#341)
- Optimize `NpmPackageIndexBuilder.seeFile` for memory consumption (#342)
- Matchbox too strict in document validation (#345)
- Duplicate ID for contained resource in IG Publisher 1.8.10 / core 6.5.7 (#344)

2025/01/24 Release 3.9.11

- remove introduced FML limitation to R5 (#329), (#331) thanks @mrunibe for PR's !
- load testing example for matchbox with jmeter
- memory leaks with precached implementation guides (#336)
- Update org.hl7.fhir.core to 6.5.5, additional validation parameters -check-references -resolution-context and -disableDefaultResourceFetcher (#334) and (#337)

2025/01/13 Release 3.9.10

- Performance improvement fml parsing (#323)
- Update org.hl7.fhir.core to 6.5.4 and hapi-fhir to 7.6.1 
- Update integration tests with correct url
- make autoinstall new ig (#325)
- support for terminology servers which require authentication (#327), thanks @echiu-infoway for support!

2024/12/09 Release 3.9.9

- Upgrade org.hl7.fhir.core to 6.4.4 and hapi-fhir to 7.6.0
- Remove the `devMode` configuration parameter, it is now enabled when `httpReadOnly` is not (#315)
- Remove the `autoInstallMissingIgs` configuration parameter, it is now enabled when `httpReadOnly` is not (#315)
- Improve the Matchbox server documentation (#315)
- Respect the 'onlyOneEngine' mode in MappingLanguageInterceptor (#316)
- Use the proper encoding when returning a transformed resource (#318)

2024/11/25 Release 3.9.8

- Allow providing map and models in the StructureMap $transform operation (#305)
- Introduce parameter 'autoInstallMissingIgs' to automatically install IGs from the public registry
  (#306)
- Introduce the configuration parameter 'devMode' to enable the development environment; it allows installing an 
  ImplementationGuide by posting its NPM package to the operation _$install-npm-package_
  (#306)
- Add filtering to the list of StructureMaps in the GUI
- Move from the hash-based Angular routing to the path-based routing
- Upgrade hapifhir org.hl7.fhir.core to 6.4.2
- Upgrade hl7.terminology to 6.1.0 (#313)

2024/11/13 Release 3.9.7

- Upgrade hapifhir org.hl7.fhir.core to 6.4.1

2024/10/24 Release 3.9.6

- Remove lucene dependencies (#301)

2024/10/24 Release 3.9.5

- Updated dependencies (#301)

2024/10/17 Release 3.9.4

- Validation: Tutorial for validating FHIR resources with [matchbox](https://ahdis.github.io/matchbox/validation-tutorial/)
- Validation: add button to copy a direct link to the validation (#296)
- Validation: support additional validation parameters (#299)
- Validation: Allow validating a resource through the GUI with URL search parameters (#288)
- Validation: Terminology: support CodeableConcept in ValueSet/$validate operation (#291)
- FML: Use FMLParser in StructureMapUtilities and support for identity transform (#289)
- FML: FML transform performance tuning #264 (via @mrunibe)
- Gazelle reports: add test to ensure https://gazelle.ihe.net/jira/browse/EHS-831 is fixed
- Upgrade hapifhir org.hl7.fhir.core to 6.3.32

2024/10/07 Release 3.9.3

- Gazelle reports: add an information message if there are no other messages (#274)
- Additional tx Parameters txLog and txUseEcosystem (#281)
- FML: updates to work with fhir-mapping-tutorial (#283)
- Container: Create config directory already in base image (#284)

2024/09/16 Release 3.9.2

- Fix security issues (#279)
- where clause on alias (#278)

2024/09/16 Release 3.9.1

- Make CORS configurable, default not activated make cors configurable (now activated) (#271)
- server API FML transforms between different FHIR versions (R4, R4B, R5) (#265), set flag xVersion
- show a notification on errors in the validation GUI (#272)
- ignore info/warnings also in slicing info (#273)
- Gazelle validation reports with no issues should pass (#274)
- update frontend dependencies
- provide version-less Gazelle profiles for current packages (#276)

2024/09/10 Release 3.9.0

- initial support for FML transforms between different FHIR versions (R4, R4B, R5) (#265), set flag xVersion
- support for FHIR R4B in engine and server (#65)
- upgrade to hapi-fhir 7.4.0 and org.hl7.fhir.core 6.3.24 (#267)
- Ignore info/warnings also in slicing info (#269)

2024/08/13 Release 3.8.10

- upgrade graphql to fix [CVE-2024-40094](https://github.com/ahdis/matchbox/security/code-scanning/83)
- Server-Side Request Forgery in axios [#117](https://github.com/ahdis/matchbox/security/dependabot/117)

2024/07/10 Release 3.8.9

- add support for dateTime (#243)
- fix code editor high-jacking of the search keyboard shortcut (CTRL + f) (#260)
- upgrade Tomcat to fix [CVE-2024-34750](https://github.com/ahdis/matchbox/security/dependabot/115)

2024/06/25 Release 3.8.8

- validation for 3 letter country codes (#259)
- making caching of txServer configurable
- add support for dateTime (#243)

2024/06/24 Release 3.8.7

- docker image for v3.8.6 not starting up (#258)

2024/06/24 Release 3.8.6

- fhirpath date add/minus with variables in fml (#243)
- update to published CDA FHIR logical model with matchbox patches 2.0.0-sd (#241)
- update frontend for high security vulnerabilities (#246)
- CH:IPS validation problem (#248)
- improved the validation GUI (#242), upgraded to angular@18
- update to hl7.fhir.core 6.3.11 (#254)
- fixed validation problems (#250),(#251),(#252)
- enable Terminology Caching (#257)

2024/06/14 Release 3.8.5

- Exception when using internal terminology server (#236)
- Extension profiles are not shown for validation anymore (#237)
- Ignore suppressWarnInfo Version independent (#239)

2024/05/27 Release 3.8.4

- R5 validation problem from EVS Client (#234)
- IPS validation with unknown extensions should not give an error (#233) 
- Only download NPM package from localhost or ci-build if already installed in container (#232)

2024/04/29 Release 3.8.3

- profile validation with different ig version issues, GUI & EVS Client (#225)
- improved the profile selection in the validation GUI
- FML: Side effect exception when updating a StructureMap (#227)

2024/04/22 Release 3.8.2

- Improvements in the Gazelle validation API
- Upgrade to Spring 6.1.6 to fix [CVE-2024-22262](https://github.com/ahdis/matchbox/security/code-scanning/59)
- Fix [CVE-2023-4043](https://nvd.nist.gov/vuln/detail/CVE-2023-4043)
- Upgrade to HAPI FHIR 7.0.2 and org.hl7.fhir.core 6.3.5 (#222)

2024/04/09 Release 3.8.1

- update to latest cda logical model 2.0.0-sd-snapshot1 (CDA Serialization issue) (#196)
- adapt the simple terminology server to the new API (#217)
- loading of ig's in dev mode into engine (#219)
- upgrade to JDK 21 (LTS)
- Path traversal in webpack-dev-middleware (#221)

2024/03/19 Release 3.8.0

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.8.0`
- update to fhir.core.version 6.3.2 (#210)
- support for target CDA observation.value as xsi:type CS (#205)
- update to latest cda logical model 2.0.0-sd-snapshot1 (Note: breaking changes for existing CDA to FHIR maps, see details in issue) (#196)
- Update to Spring 6.1.5 to fix [CVE-2024-22259](https://github.com/ahdis/matchbox/security/dependabot/105)
- Update to Tomcat 10.1.19 to fix [CVE-2024-24549](https://github.com/ahdis/matchbox/security/dependabot/104)
- Update frontend dependencies
- Fixed invalid imports in FhirPathR4 [#5](https://github.com/ahdis/matchbox-int-tests/issues/5)

2024/03/07 Release 3.7.0

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.7.0`
- Implemented the new Gazelle validation API (#141)
- Fixed some validation GUI issues (#207)
- Renamed the keyword "current" to "last" for Implementation Guide versions (#206)
- Added support for R5 (#55)
- Fixed an XXE vulnerability in the XmlParser [#45](https://github.com/ahdis/matchbox/security/code-scanning/45)
- Upgraded to HAPI FHIR 7.0.1

2024/02/28 Release 3.6.1

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.6.1`
- Fixed support for the date format `YYYYMMDDHHMMSS.UUUU[+|-ZZzz]` (#202)

2024/02/27 Release 3.6.0

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.6.0`
- Upgraded to HAPI FHIR 7.0.0 and org.hl7.fhir.core 6.1.2.2 (#191)
- Added matchbox validation API tests (#193)

2024/01/31 Release 3.5.4

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.5.4`
- The application now stops if it fails to load an IG, instead of continuing running without an engine (#171)
- GUI: improved the validation interface (#177)
- Dependency upgrade to fix various security issues (see https://github.com/ahdis/matchbox/security/dependabot and 
  https://github.com/ahdis/matchbox/security/code-scanning)
- Added security scanners for the Java code, Java dependencies and Docker image

2024/01/05 Release 3.5.3

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.5.3`
- Updated `hl7.terminology` from 5.3.0 to 5.4.0 (#174)
- Prevented initializing a matchbox engine in `only_load_packages` mode (#172)
- Fixed the issue count in validation results (#173)
- Improved the validation interface
- GUI: updated to Angular 17

2023/12/27 Release 3.5.2

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.5.2`
- IG ballot versions are not considered "current" if the same version, non-balloted is also loaded (#168)
- Removed wrong warning about R5 specials not being loaded (#167)
- Fixed loading of hl7.terminology (#166)
- Added onlyOneEngine and httpReadOnly flags to the validation OperationOutcome (#164)
- Implemented feature to suppress warning/information-level issues from validation result (#163)
- Fixed configuration of the terminology server when onlyOneEngine mode is used (#160)
- Improved common error messages about engine malfunctions (#159)
- Improved waiting loop for the validation engine initialization (you should not get the "engine not ready" error 
  message anymore)
- Reworked exception handling and logging in the validation engine
- Updated the validation OperationOutcome to include more information, the GUI was also updated

2023/12/11 Release 3.5.1

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.5.1`
- The terminology system advertises support for more code systems

2023/12/08 Release 3.5.0

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.5.0`
- Upgraded to HAPI FHIR 6.10.0 and Core 6.1.16
- Implemented an HTTP read-only mode (#158)
- Implemented a simple terminology server for offline validation (#152)
- Upgraded logback to fix CVE-2023-6378
- Fixed a bug in package loading on Windows filesystem

2023/10/05 Release 3.4.5

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.4.5`
- CDA Logical Model update for xsi-type ST (#145)

2023/10/03 Release 3.4.4

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.4.4`
- CDA Logical Model update for xsi-type ST (#145)
- update hl7.terminology package from 5.1.0 to 5.3.0 (#146)
- Validation: Upload of new IG over API does not configure it for validation (#144)

2023/09/20 Release 3.4.3

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.4.3`
- FML: Contained ConceptMap in StructureMap does not work for transformation (#137)
- FML: POST / PUT for StructureMap should return HTTP error code 404 instead of 200 in deployment mode (#133)
- FHIR Validation problem with not support R5 extensions (#135)
- FHIR Validation Errors for display values should only be warnings (#132)
- GET all and query for url is not working in development mode (#129)
- matchbox app assumed matchboxv3 as the app location (#128)
- FHIR R4 validation error with cross version Extension for R5 (#138)

2023/09/05 Release 3.4.2

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.4.2`
- Query all conformance resources by type (#129)

2023/09/04 Release 3.4.1

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.4.1`
- development mode to create conformance resources (#125)
- matchbox version in capability statement [matchbox#126](https://github.com/ahdis/matchbox/issues/126)

2023/08/30 Release 3.4.0

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.4.0`
- Updated to HAPI FHIR 6.8.0 and Core 6.0.22
- Added support for custom paths with the filesystem package cache manager

2023/08/09 Release 3.3.3

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.3.3`
- Upgraded Jackson to allow parsing longer JSON documents

2023/08/09 Release 3.3.2

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.3.2`
- Increased the max heap to 2.5 giga to allow loading more IGs

2023/07/27 Release 3.3.1

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.3.1`
- Updated to HAPI FHIR 6.6.2
- GUI: updated to Angular 16
- Fix hl7#terminology version in MatchboxEngineSupport
- GUI: all IGs are now showing, fixes #119
- GUI: remove the backend URL field, fixes #84
- Improve the MatchboxEngineBuilder, fixes #113
- Prepare for R4B/R5 support

2023/07/10 Release 3.3.0

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.3.0`
- Updated to Core 6.0.1 and hapi-fhir 6.6.0
- Updated to hl7#terminology 5.1.0
- Loaded hl7.fhir.uv.extensions.r4 1.0.0
- Improved testing

2023/05/15 Release 3.2.3

- `docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.2.3`
- fix validation engine caching mechanism

2023/05/08 Release 3.2.2

- docker pull europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.2.2
- dependency upgrade (core 5.6.971, HAPI 6.4.4, Spring 5.3.27, Spring Boot 2.7.11)
- replaced IgLoaderFromClassPath with #loadPackage()

2023/04/05 Release 3.2.1

- docker pull \
   europe-west6-docker.pkg.dev/ahdis-ch/ahdis/matchbox:v3.2.1
- reenable proxy support for downloading packages
- update to core 5.6.116

2023/03/06 Release 3.2.0

- updated CDA core logical model 2.0 and added tests
- docker multiarchitecture support and ci-build setup (#76)
- proxy support for downloading packages, thanks @ValentinLorand for your [PR](https://github.com/ahdis/matchbox/pull/74), (#76)
- matchbox-server: disable caching for specific engines / implementation guides (#77)
- update to core 5.6.100 and hapi-fhir 5.4.1 for r4 and r5 maps support (#81)

2023/02/01 Release 3.1.0

- Reenable FHIR Mapping Language tutorial, xml and json issues with matchbox (#51)
- Enable create and update on conformance resources (#70), valid for 60 minutes (not persisting)
- GUI: more intuitive order for validation (#69)
- GUI: paged ig's page does not work (#67)
- Update to https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/5.6.92 and hapi-fhir 6.2.5
- validation difference to HL7 FHIR validator (#71): only selected ig (and dependencies) for selected canonical will be used for validation if configured on matchbox (including no dynamic loading of packages depending on meta.profile)
- spurios validation erros with package validation (#72)
- Fixed package configuration, not loading additional ig / conformance resources (#71)
- loading IG from package by filepath does not work (#26)
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox:v313

2023/01/16 Release 3.0.0

- Update to https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/5.6.88
- Extracting matchbox-engine out of matchbox for validation and transformation with standalone validation engine
- CDA transformation: Updating to latest [CDA Core 2.0 logical model](cda-logical-model/index.html) with lab/pharm additions, [package](https://github.com/ahdis/cda-core-2.0/releases/download/v0.0.4-dev/cda-core-2.0.2.1.0-cibuild.tgz)
- matchbox-server for validation and transformation but not storage of FHIR resources
- cda to fhir: decimal in cda allows spaces (#62)
- Mapping of xmlText fails (#61)
- removing questionnaire viewer and mobile access gateway gui

2022/09/11 Release 2.4.0

- hapi-fhir 6.2.0 and org.hl7.fhir.core 5.6.43
- update mobile access
- ihe.iti.pmir#1.5.0 cannot be uploaded to matchbox (#59): removed Subscription from resources to import
- show all cda2fhir and fhir2cda maps (#58)
- hapi.fhir.version: 6.2.0-PRE5-SNAPSHOT and fhir.core.version 5.6.65

2022/07/11 Release 2.3.0

- favicon fixed (#53)
- add possiblity to add a static file location (#57)

2022/06/08 Release 2.2.0

- FHIR Mapping Language tutorial, xml and json issues (#51)
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox:v220

2022/05/25 Release 2.1.0

- hapi-fhir 6.0.0 and org.hl7.fhir.core 5.6.43
- Validation: CapabilityStatement caching fixed (#43)
- prototype [SDC $assembly operation](http://hl7.org/fhir/uv/sdc/OperationDefinition-Questionnaire-assemble.html) (#46)
- Enable SDC extraction with unknown ValueSets (#48)
- Patch for FHIR Mapping Language: funcMemberOf/resolveValueSet: Not Implemented Yet (#49)
- validation without terminology server and with hl7.terminology (#50)
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox:v210

2022/04/28 Release 2.0.0

- version of ig, validator and matchbox should be provided in the validation report (#40)
- hapi-fhir 6.0.0-PRE10-SNAPSHOT and org.hl7.fhir.core 5.6.43
- allow xml in gui for validation (#38)
- mobile access gateway gui: prefix DocumentEntry.identifier with urn:uuid in GUI (#41)
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox:v200

2022/03/21 Release 1.9.1

- custom log banner, thanks [ralych](https://github.com/ralych)
- Fixed StructureMap transformation [issue core](https://github.com/hapifhir/org.hl7.fhir.core/issues/771) and [issue#37](https://github.com/ahdis/matchbox/issues/37)

2022/03/10 Release 1.9.0

- Updated to hap-fhir 5.7.0, fhir.core.version (validator) 5.6.27
- Extended Mobile Access Gateway support for PMP (replacing FHIR documents with selected Patient in Mobile Access Gateway, transforming to CDA and MDH publish)
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox:v190
- docker-compose setup for postgres and for postgres and swiss igs

2022/02/21 Release 1.8.2

- OAuth integration for [Mobile Access Gateway](https://github.com/i4mi/MobileAccessGateway) in webapp

2022/02/21 Release 1.8.1

- Parsing of bundles adds additional contained resources [#11|(https://github.com/ahdis/matchbox/issues/11)

2022/02/08 Release 1.8.0

- Integrate webapp running on matchbox port and root itself (#35)
- NPM can be downloaded with Accept:application/gzip on Implementation Guide Resource

2022/01/13 Release 1.7.1

- JSON POST Requests have a size limit (filler issue) (#33)
- FHIRPathEnginge construction is expensive (#31)
- SNOMED CT Code validation problem for Quantity in Medication.amount (#30)
- Validation: Uploaded StructureDefinitions via NPM are not available in same session for $validate (#29)
- StructureMap transformation: Bundle request element not correctly ordered (#27)
- Error on release V1.6.0 (#24), thanks [@delcroip](https://github.com/delcroip)
- Integrated [PR](https://github.com/ahdis/matchbox/pull/25) and [PR](https://github.com/ahdis/matchbox/pull/32) for translate in Structure Map, thanks [@aralych](https://github.com/ralych)
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox:v171

2022/01/04 Release 1.6.0

- extend FHIR API based on Implementation Guide NPM packages (#23)
- add spring actuator for health checks (#22)
- disable special questionnaire validation (#21)
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox:v160

2021/12/17 Release 1.5.0

- updated hapi-fhir to 5.6.0
- patched slicing validation problems in [bundle](https://github.com/ahdis/matchbox/issues/15)
- activated $expand operation on ValueSet
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox:v150

2021/09/14 Release 1.4.0

- updated hapi-fhir to 5.5.1, no more dependencies on forked packages
- $extract on QuestionnaireResponse for StructureMap based extraction
- support for the $transform operation for StructureMap
- FHIR Mapping Language Support (POST FHIR Mapping language, transform)
- fixed issues #7 and #8 (custom SearchParmeters and validation)
- public test instance https://test.ahdis.ch/matchbox/fhir
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox:v140
- swiss epr release: docker pull eu.gcr.io/fhir-ch/matchbox-swissepr:v140

2021/07/05 Release 1.3.0

- updated hapi-fhir to 5.5.0-PRE5-SNAPSHOT with patches for hapi-fhir and org.hl7.fhir.core (dev branch on ahdis foreach project)
- updated swiss epr implementation guides to STU2 Ballot
- renamed project to matchbox-validator
- base release with no ig's configured: docker pull eu.gcr.io/fhir-ch/matchbox-validator:v130
- swiss epr release: docker pull eu.gcr.io/fhir-ch/matchbox-validator-swissepr:v130
- testsystem endpoint for siwssepr validator: https://test.ahdis.ch/matchbox-validator/fhir

2020/12/23 Release 1.2.0

- updated hapi-fhir to 5.2.0
- updated ch-epr-mhealth to 0.1.2
- Release is available here:
  docker pull eu.gcr.io/fhir-ch/hapi-fhir-jpavalidator:v120

2020/10/22 Release 1.1.0

- updated hapi-fhir to (21.10.2020) and spring-boot
- updated fhir.core.version 5.1.15, later is not yet possible due to class name changes
- [fixed EHS-439](https://github.com/ahdis/hapi-fhir-jpaserver-validator/issues/2) added testcase for EHS-439 to verify correct behaviour with fhir.core.version 5.1.15 https://github.com/hapifhir/org.hl7.fhir.core/releases/tag/5.1.15
- [fixed Parameters evaluation](https://github.com/ahdis/hapi-fhir-jpaserver-validator/issues/1) two different versions for calling the $validate operation: with Parameters resource and containing the resource to validate within as additional name "resource" parameter
  with Resource to validate directly according to [7.5.5 Asking a FHIR Server](https://www.hl7.org/fhir/validation.html#op)
- [fixed EHS-431](https://gazelle.ihe.net/jira/browse/EHS-431) Validator crashes and does not give a result if the JSON starts with a [ ] (square bracket).
- [fixed EHS-419](https://gazelle.ihe.net/jira/browse/EHS-419) warning instead of crash for Byte order mark in validation request
- changed docker build: ig's will be installed during docker build process, no connection to the internet is needed for validation
- [Validation Test Suite for all examples in the loaded ig's](https://github.com/ahdis/hapi-fhir-jpaserver-validator/blob/ig/src/test/java/ch/ahdis/validation/IgValidateR4Test.java) checking that they can be validated with no errors with the $validate operation
- [Validation Test Suite with hapi-fhir-client for individual examples](https://github.com/ahdis/hapi-fhir-jpaserver-validator/blob/ig/src/test/java/ch/ahdis/validation/IgValidateRawProfileTest.java)
- [Experimental: Validation Test Suite based on on](https://github.com/ahdis/hapi-fhir-jpaserver-validator/blob/ig/src/test/java/ch/ahdis/validation/CoreValidationTests.java) [fhir-testcases](https://github.com/FHIR/fhir-test-cases/tree/master/validator) (only R4, no test-cases from ig's, valuesets or with profiles yet)

2020/09/02 Release 1.0.0

- system level $validate operation for $ig's
- based on hapi-fhir-jpaserverstarter 5.1.0
