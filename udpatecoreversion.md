# org.hl7.fhir.core

matchbox depends on org.hl7.fhir.core. the project is available on [github](https://github.com/hapifhir/org.hl7.fhir.core) and does frequent releases https://github.com/hapifhir/org.hl7.fhir.core/releases which have to be integrated in matchbox.

matchbox has patched a few classes, that's why an update cannot be done just through referencing mvn.

the following steps need to be performed:

## 1. Sync the forked project and checkout the release tag

```
cd ../org.hl7.fhir.core/
git checkout master
git fetch upstream
git merge upstream/master
git push
```

Check out the latest release tag (e.g. `v6.9.1`):

```
git checkout -b oe_$(git describe --tags --abbrev=0)
cd ../matchbox
```

**Note:** If `git merge upstream/master` has conflicts, you can skip the merge and directly checkout the tag:
```
git fetch upstream --tags
git checkout -b oe_v6.9.1 v6.9.1
```

## 2. Update matchbox version references

Update `fhir.core.version` in the root `pom.xml` to the new version:

```xml
<fhir.core.version>6.9.1</fhir.core.version>
```

## 3. Run updatehapi.sh to copy fresh files

```
./updatehapi.sh
```

This copies files from `../org.hl7.fhir.core/` into `matchbox-engine/src/main/java/`. After this step, all matchbox patches are lost and need to be re-applied.

**Note:** If files listed in `updatehapi.sh` have been removed in the new core release (e.g. `Params.java` was removed in 6.9.1 due to picocli refactoring), the copy will fail for those files. Check if matchbox imported or used those files — if not, they can be safely ignored.

## 4. Re-apply matchbox patches

All matchbox-specific patches are marked with `matchbox patch` comments in the source code. Use `git diff` to review what `updatehapi.sh` overwrote, then manually re-apply each patch.

### Patched files and their patches

The following files have matchbox-specific patches (as of the 7.0.11 update, versionless R6 modules):

| File | Patch Description | Issue |
|------|------------------|-------|
| `BaseWorkerContext.java` | `BinaryLoader` keeps a provider for its file instead of the whole `NpmPackage` | #597 |
| `BaseWorkerContext.java` | `retain()`: objects kept alive as long as the context and its copies | memory |
| `BaseWorkerContext.java` | Locale handling (preserve locale across engine copies) | #425 |
| `BaseWorkerContext.java` | `copy()` copies the inner sets/maps of `oidCacheManual` and `validationCache` (`allResourcesById` is copied upstream since 7.0.2) | #608 |
| `BaseWorkerContext.java` | `copy()` gives the copy its own memory only `TerminologyCache` instead of sharing the original's | #721 |
| `BaseWorkerContext.java` | `codingForCacheKey()`, `codeableConceptForCacheKey()`: the validation and subsumes cache keys of a Coding without a version contain the version of the code system the context has (expansions not yet) | #721 |
| `BaseWorkerContext.java` | Duplicate resource handling (no exception for duplicates) | #227, #452 |
| `BaseWorkerContext.java` | `registerOids()`, `getResourceVersion()` for lazy loaded proxies | #627 |
| `BaseWorkerContext.java` | Remove the narrative of resources loaded from packages | #566 |
| `BaseWorkerContext.java` | fhirVersioned URL stripping in fetchResourceWithExceptionByVersion | #265 |
| `CanonicalResourceManager.java` | `getVersion()`, `getMasterVersion()` without parsing proxies | #627 |
| `ValueSetValidator.java` | No error for an include with an unknown code system when inferring the system of a code, if the include lists its concepts (UCUM `units-of-time` without a terminology server, since 7.0.5) | offline validation |
| `ValueSetValidator.java` | `addInvalidValueSetIssues`: a value set that lists codes of a special code system (`urn:ietf:rfc:3986`, every URI is a code) is not reported as not valid (since 7.0.7, made `conformsTo()` fail for the IHE MHD DocumentReference profiles) | CH EPR FHIR integration tests |
| `BaseLoaderRN.java`, `R3/R4/R4B/R5ToRNLoader.java` | `skipNarrative`: don't parse the narrative | #614 |
| `FilesystemPackageCacheManager.java` | Core, terminology, extensions and xver packages from the classpath | packages |
| `ProfileUtilities.java` | findProfile | #424 |
| `Element.java` | Type of converted choice elements in `convertToElement` | FML |
| `XmlParser.java` | ST.r2b datatype handling, whitespace of non string types for CDA | #439 |
| `StructureMapTools.java` | `actualType` given as the alias of a structure (no `matchbox patch` marker) | #67 |
| `TestDataFactory.java` | 3-param lookup | core #1942 |
| `BaseValidator.java` | ruleInv suppression uses invId instead of theMessage | Validation |
| `BundleValidator.java` | Profile-based validation of document bundle entries | #348 |
| `InstanceValidator.java` | warnings of referenced resources don't fail the referrer (#543), xver extensions (#138), resolveReferencesInBundle (#359, with a `ValidationFrame` of its own since 7.0.11), `policyForReference()` of a Reference gets the `ValidationContext` as for a canonical, so that `ValidationPolicyAdvisor` can read `allowExamplesInReferences` (since 7.0.11, hapifhir/org.hl7.fhir.core#3005) | Multiple |

matchbox-server overrides HAPI FHIR classes that HAPI builds with an older core: `HapiWorkerContext` (DSTU3, R4, R4B,
R5), `WorkerContextValidationSupportAdapter` and `TermReadSvcImpl` (the version convertors have no conversion path
since 7.0.2). The R5 `HapiWorkerContext` has a `matchbox patch`: `getDefinitionsVersion()` returns 0 instead of
throwing HAPI-2861, the R5 `FHIRPathEngine` asks for it in its constructor since 7.0.7. Compiling and the bytecode scan
don't find this kind of break, only starting a server of that FHIR version does (`MatchboxApiR5Test`). The R4 and
R4B `SearchParamExtractor` call `setLegacyFunctionArgumentFocus(true)` on their `FHIRPathEngine` (since 7.0.10),
to evaluate function arguments as HAPI FHIR does.

`FHIRPathHostServices.java` is no longer a patched copy since 7.0.11: its patches, `resolve()` in the Bundle (#359)
and `conformsTo()` with the validator and the settings of the engine, are in `MatchboxFHIRPathHostServices`, which
`MatchboxStructureMapUtilities` installs with `StructureMapTools.setHostServices()`.

Since 7.0.11 a validator from `ValidationEngine.getValidator(format)` has no settings and no session of its own (the
`InstanceValidator` was reorganised for multi-threading): they're passed to each `validate()` in a `ValidationFrame`,
and the deprecated setters and getters of the validator throw. `MatchboxEngine` sets the extensions it allows in
`getValidatorSettings(InstanceValidatorParameters)`, and validates with a frame. `ValidationPolicyAdvisor` reads the
settings from the `ValidationContext` it gets as the appContext. The matchbox-server rewrite of `HTMLClientLogger`
moved with the core class to `org.hl7.fhir.utilities` and extends `BaseClientLogger`; the retry count is gone from
`IWorkerContext`, so the HAPI FHIR overrides no longer implement `getClientRetryCount()` and `setClientRetryCount()`.
The patched core classes use `@SuppressFBWarnings`: `spotbugs-annotations` is a provided, optional dependency of
matchbox-engine, as in core.

Since 7.0.10 `ValidationEngine` has the fetch cache that `MatchboxEngine` had (`fetch()`, `setFetchCacheMaxSize()`),
`MatchboxEngine` inherits it.

### Strategy for re-applying patches

Use a three-way merge per file, with the old core release as the base, the matchbox file as ours and the new core
release as theirs; it keeps the patches and the upstream changes, conflicts show where both changed the same code:

```bash
cd ../org.hl7.fhir.core
git show 7.0.1:$FILE > /tmp/base.java   # the core release matchbox was on
git show 7.0.2:$FILE > /tmp/theirs.java # the new core release
cd ../matchbox
git merge-file -p $MATCHBOX_FILE /tmp/base.java /tmp/theirs.java > /tmp/merged.java
```

- A patch that is done upstream is either merged without a difference to the new release or shows up as a conflict
  (take the upstream side and drop the patch).
- Line endings: the matchbox files are LF, also in the working copies on Windows (`.gitattributes`). The core files are
  LF in the releases after 7.0.10 (hapifhir/org.hl7.fhir.core#2958), some are CRLF in 7.0.10 and older. For an update
  from 7.0.10 or older, strip the CRs of base and theirs (`git show 7.0.10:$FILE | tr -d '\r' > /tmp/base.java`),
  otherwise every line conflicts.
- A Windows working copy checked out before matchbox had a `.gitattributes` keeps its CRLF `.java` files until they
  are checked out again. In Git Bash, with no uncommitted changes to `.java` files (they would be lost):
  `git ls-files -z '*.java' | xargs -0 rm && git checkout -- '*.java'`.
- A file whose patches are all done upstream is removed from matchbox and from `updatehapi.sh` (e.g.
  `CanonicalResourceProxy.java` in 7.0.7).
- Count the `matchbox patch` markers per file before and after, and check the new core release notes for changes in
  the same files that make a patch obsolete although the code differs.
- Compiling isn't enough for the HAPI FHIR jars: scan their bytecode for references to core classes and members that
  are missing in the new release (see the `ILoggingService` move in 7.0.0).

## 5. Handle API changes

Common types of API changes between core versions:

- **New method parameters**: e.g. `VersionResolutionRules` parameter added to `fetchResource`, `resolveURL`, etc.
- **Method renames**: e.g. `IsNoService()` → `isNoService()` in 6.9.1
- **Signature changes**: e.g. `validate()` now takes `InstanceValidatorParameters` instead of `List<String>` profiles
- **New constants**: e.g. `DEF_GROUP_NAME` for anonymous group rules in StructureMap
- **Removed classes**: e.g. `Params.java` removed in 6.9.1 (picocli refactor)

Check the core release notes and changelog for breaking changes.

`MatchboxEngine` overrides two methods of `ValidationEngine` with copies of their core code, to apply its transform
limits (#731): `transform(ByteProvider, FhirFormat, String)` and `transformVersion`, with the part they share in
`prepareCoreTransform` and the private `getSourceResourceFromStructureMap` and `getMapId` (as `getVersionMapId`).
Compare them with the new `ValidationEngine` and take over its changes.

## 6. Build and test

```bash
# Compile first to catch API changes
cd matchbox-engine
mvn clean compile

# Fix any compilation errors, then run tests
mvn clean test

# Also compile the server
cd ../matchbox-server
mvn clean compile
```

### Common test failures after a core update

- **Changed error message IDs**: The validator may use different message keys (e.g. `Extension_EXTP_Context_Wrong` vs `Extension_EXTP_Context_Wrong_VER`). Check the `Messages.properties` in `org.hl7.fhir.utilities`.
- **Changed message text format**: Error messages may include additional information (e.g. version in extension URLs).
- **CDA type matching**: CDA StructureDefinitions may change their `type` field format (short name vs full URL). The `matchesType` method in StructureMapUtilities handles this.
- **Whitespace handling**: XML attribute whitespace may be preserved differently between versions.
- **New validator behavior**: The InstanceValidator may require explicit factory setup (e.g. `context.setValidatorFactory(new InstanceValidatorFactory())`).

## 7. Create PR

After all tests pass, create a branch and PR with the changes.
