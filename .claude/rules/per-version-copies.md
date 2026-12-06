---
paths:
  - "matchbox-server/src/main/java/org/hl7/fhir/*/hapi/ctx/**"
  - "matchbox-server/src/main/java/ca/uhn/fhir/jpa/searchparam/extractor/**"
  - "matchbox-server/src/main/java/ca/uhn/fhir/jpa/starter/common/FhirServerConfig*.java"
  - "matchbox-engine/src/main/java/org/hl7/fhir/convertors/loaders/loaderRN/**"
  - "matchbox-server/src/main/java/ch/ahdis/matchbox/**/*R4.java"
  - "matchbox-server/src/main/java/ch/ahdis/matchbox/**/*R4B.java"
  - "matchbox-server/src/main/java/ch/ahdis/matchbox/**/*R5.java"
---

# Per-version copies

Some classes exist once per FHIR version and carry the same matchbox change:

- `HapiWorkerContext` of DSTU3, R4, R4B and R5 (`matchbox-server/.../org/hl7/fhir/<version>/hapi/ctx/`)
- `SearchParamExtractorR4`, `R4B`, `R5`
- `FhirServerConfigR4`, `R4B`, `R5`
- the package loaders `R3ToRNLoader`, `R4ToRNLoader`, `R4BToRNLoader`, `R5ToRNLoader` (with `BaseLoaderRN`)
- matchbox's own providers per version in `matchbox-server/.../ch/ahdis/matchbox`: `ImplementationGuideProviderR4`,
  `R4B`, `R5`, `QuestionnaireAssembleProvider*`, `QuestionnaireResponseExtractProvider*`,
  `OperationOutcomeResourceProvider*`, `SearchParameterResourceProvider*`. These are the copies that drift most easily.

When you change one, find the others (`find . -name '<Class>*.java' -not -path '*/target/*'`) and apply the same change
where they share the logic. If you leave one unchanged on purpose, say why. When reviewing, flag copies that diverge
without a reason, not the fact that the copies exist.
