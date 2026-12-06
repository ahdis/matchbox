---
paths:
  - "matchbox-engine/src/main/java/org/hl7/fhir/**"
  - "matchbox-server/src/main/java/org/hl7/fhir/**"
  - "matchbox-server/src/main/java/ca/uhn/fhir/**"
  - "updatehapi.sh"
  - "udpatecoreversion.md"
---

# Patched copies of org.hl7.fhir.core and HAPI FHIR classes

Most files here are copies of classes of org.hl7.fhir.core (`matchbox-engine/.../org/hl7/fhir/**`, copied by
`updatehapi.sh`; `matchbox-server/.../org/hl7/fhir/services/utilities/HTMLClientLogger.java`, decompiled from the
core jar) and of HAPI FHIR (`matchbox-server/.../ca/uhn/fhir/**`, the `HapiWorkerContext` and
`WorkerContextValidationSupportAdapter` in `matchbox-server/.../org/hl7/fhir/**`). They replace the class of the
dependency on the classpath.

Not copies, and not subject to this rule: `ca/uhn/fhir/jpa/starter/**` (from hapi-fhir-jpaserver-starter, the
`upstream` remote, largely matchbox's own code by now), the `Mb*` classes in `ca/uhn/fhir/jpa/**` (e.g.
`MbInstalledStructureDefinitionEntity`) and the `Mcp*Bridge` classes in `ca/uhn/fhir/rest/server` (matchbox's MCP
server). A class with no upstream counterpart is matchbox's own code.

For the copies: Every core or HAPI FHIR update merges matchbox's changes into the new version of the class with a three-way
merge (see `udpatecoreversion.md`), so:

- Mark each change with a comment that contains `matchbox patch` (case-insensitive, `grep -i "matchbox patch"` finds
  them all), the reason and the issue, and close a block with `// END matchbox patch` (or `matchbox patch end`), e.g.
  `// matchbox patch: <why> (#NNN)` … `// END matchbox patch`. Unmarked changes get lost in the next update, or can't
  be told apart from upstream code.
- Document it: for a core class, the row of the class in the table of `udpatecoreversion.md` (class, what the patch
  does, issue); for a HAPI FHIR class, the comment in the class and the HAPI FHIR part of `udpatecoreversion.md` or
  `updatehapi.sh`, and the changelog entry.
- Change as little as possible, and keep the upstream formatting, indentation and line endings, so the next three-way
  merge applies cleanly. No reformatting, no import clean-up, no refactoring of upstream code.
- Prefer a change outside the copy (a subclass, an override in `MatchboxEngine`, a hook) when it can do the job.
- A patch that fixes a bug of org.hl7.fhir.core (rather than adding behaviour only matchbox needs) also goes upstream,
  with the `fhir-core-pr` skill of `ahdis/org.hl7.fhir.core`. Name the core PR in the patch comment and in the table,
  so the patch can be dropped when matchbox moves to the core release with the fix.
- A new copy of a class goes into `updatehapi.sh` (or its HAPI FHIR part), with the
  version it was copied from.

When reviewing a change to these files, check: the markers and the table row are there; the diff touches only the
patch (compare with the upstream class of the version in `pom.xml`, e.g.
`git -C ../org.hl7.fhir.core show <version>:<path>`); and the same patch is applied to the other copies that share the
logic (see `.claude/rules/per-version-copies.md`).

To compare with upstream, use the source path of the class as in `updatehapi.sh` (e.g.
`org.hl7.fhir.validation/src/main/java/...` for core), not the matchbox path:
- org.hl7.fhir.core: `git -C ../org.hl7.fhir.core show <fhir.core.version>:<source path>`
- HAPI FHIR: `git -C ../hapi-fhir show v<hapi.fhir.version>:<source path>`

The versions are the properties of the same names in the root `pom.xml`.
