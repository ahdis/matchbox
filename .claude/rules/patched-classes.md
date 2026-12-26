---
paths:
  - "matchbox-engine/src/main/java/org/hl7/fhir/**"
  - "matchbox-server/src/main/java/org/hl7/fhir/**"
  - "matchbox-server/src/main/java/ca/uhn/fhir/**"
  - "updatehapi.sh"
  - "udpatecoreversion.md"
---

# Patched copies of org.hl7.fhir.core, HAPI FHIR and starter classes

The files under these paths are of four kinds:

1. **Copies of org.hl7.fhir.core classes**: `matchbox-engine/.../org/hl7/fhir/**`. They are copied by `updatehapi.sh`,
   and every core update merges matchbox's changes into the new version with a three-way merge. The patches are listed
   in the table of `udpatecoreversion.md`.
2. **Copies of HAPI FHIR classes**: most of `matchbox-server/.../ca/uhn/fhir/**` (e.g. `BaseParser`, `JpaConfig`,
   `PackageLoaderSvc`, `TermReadSvcImpl`, `SearchParamExtractorR4`/`R4B`/`R5`), plus `HapiWorkerContext` and
   `WorkerContextValidationSupportAdapter` in `matchbox-server/.../org/hl7/fhir/**`. They are updated with HAPI FHIR,
   from the tag of `hapi.fhir.version`.
3. **Code from hapi-fhir-jpaserver-starter** (the `upstream` remote, merged from there): `ca/uhn/fhir/jpa/starter/**`,
   `ca/uhn/fhir/jpa/mdm/MdmConfig*`, and the MCP bridges in `ca/uhn/fhir/rest/server` (`AbstractMcpBridge`,
   `McpMatchboxBridge`, `McpFhirReadBridge`, `McpFhirWriteBridge`, reworked from the starter's `McpFhirBridge`).
   Much of it is matchbox's own code by now.
4. **Matchbox's own code**: classes with no upstream counterpart, e.g. the `Mb*` classes in `ca/uhn/fhir/jpa/**`
   (`MbInstalledStructureDefinitionEntity`). Change them like any other matchbox code.

`matchbox-server/.../org/hl7/fhir/utilities/HTMLClientLogger.java` is special: a rewrite of the core class on the core
`BaseClientLogger` (Prism highlighting and a summary of the `$validate-code` requests). It replaces the core class of
the same name on the classpath of the server, and isn't merged three-way. Check it by hand when a core update changes
the upstream class or `BaseClientLogger`.

## Changing a copy (kinds 1 and 2) or a file that still follows a starter file (kind 3)

- Mark a new change with `// matchbox patch: <why> (#NNN)`, and close a block with `// END matchbox patch`. Unmarked
  changes get lost in the next update, or can't be told apart from upstream code.
- The existing patches don't follow one form. Besides `matchbox patch` (in any case) there are `MATCHBOX FIX`,
  `matchbox-patch`, `matchbox-engine PATCH`, `MATCHBOX:`, `// matchbox …`, `added by matchbox`, a bare
  `// patch https://github.com/ahdis/matchbox/issues/…`, and patches without the word matchbox (e.g.
  `NpmPackageVersionResourceEntity`: `// FIXME added both function`). `grep -n -i -E 'matchbox|ahdis'` in a copy finds most of them, but only a diff
  against the upstream class (see "Comparing with upstream") finds all. Don't rewrite old markers in passing: that
  changes lines the next merge has to carry.
- Document it. For a core class, add or update the row of the class in the table of `udpatecoreversion.md` (class,
  what the patch does, issue). For a HAPI FHIR class, the comment in the class, the HAPI FHIR part of
  `udpatecoreversion.md` or `updatehapi.sh`, and the changelog entry. For starter code, the comment is enough.
- Change as little as possible, and keep the upstream formatting, indentation and line endings, so the next merge
  applies cleanly. No reformatting, no import clean-up, no refactoring of upstream code.
- Prefer a change outside the copy (a subclass, an override in `MatchboxEngine`, a hook) when it can do the job.
- A patch that fixes a bug of org.hl7.fhir.core (rather than adding behaviour only matchbox needs) also goes upstream,
  with the `fhir-core-pr` skill of `ahdis/org.hl7.fhir.core`. Name the core PR in the patch comment and in the table,
  so the patch can be dropped when matchbox moves to the core release with the fix.
- A new copy of a core or HAPI FHIR class goes into `updatehapi.sh` (or its HAPI FHIR part), with its source path.
- Apply the same patch to the other copies that share the logic (see `.claude/rules/per-version-copies.md`).

## Comparing with upstream

Use the source path of the class in the upstream repository, not the matchbox path. `updatehapi.sh` has it for the
classes it copies. For the others, find it in the tag:

```bash
git -C ../org.hl7.fhir.core ls-tree -r --name-only <fhir.core.version> | grep '/<Class>.java$'
git -C ../hapi-fhir ls-tree -r --name-only v<hapi.fhir.version> | grep '/<Class>.java$'
```

Then show the class with `git -C ../org.hl7.fhir.core show <fhir.core.version>:<source path>` or
`git -C ../hapi-fhir show v<hapi.fhir.version>:<source path>`. The versions are the properties of the same names in the
root `pom.xml`. If a class exists in several HAPI FHIR modules (e.g. `ResourceParameter` in `hapi-fhir-client` and
`hapi-fhir-server`), the server one is the right one.

When reviewing a change to these files, check three things. New changes are marked `matchbox patch` and documented
(don't flag the older marker forms above). The diff
touches only the patch, compared with upstream as above. And the other copies got the same patch.
