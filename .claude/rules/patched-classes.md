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

`matchbox-server/.../org/hl7/fhir/services/utilities/HTMLClientLogger.java` is special: a rewrite of the core class
(decompiled, then changed: R4 `FhirContext` pretty-printing). It isn't merged three-way. Check it by hand when a core
update changes the upstream class.

## Changing a copy (kinds 1 and 2) or a file that still follows a starter file (kind 3)

- Mark each change with a comment that contains `matchbox patch` (case-insensitive, `grep -i "matchbox patch"` finds
  them all), the reason and the issue. Close a block with `// END matchbox patch` (or `matchbox patch end`), e.g.
  `// matchbox patch: <why> (#NNN)` … `// END matchbox patch`. Unmarked changes get lost in the next update, or can't
  be told apart from upstream code.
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

When reviewing a change to these files, check three things. The markers and the documentation are there. The diff
touches only the patch, compared with upstream as above. And the other copies got the same patch.
