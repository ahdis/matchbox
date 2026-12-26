package ch.ahdis.matchbox.engine.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.CodeableConcept;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.terminology.utilities.TerminologyCache;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import ch.ahdis.matchbox.engine.MatchboxEngine;

/**
 * Regression test for #721: an engine for an IG is a copy of the main engine (see MatchboxEngineSupport in the server),
 * and the copy shared the terminology cache of the main engine (BaseWorkerContext.copy: {@code txCache = other.txCache}).
 * <p>
 * The cache key of the validation of a Coding without a version doesn't contain the version of the code system that
 * the engine resolves it to. Two engines with different versions of a code system (e.g. two versions of the same IG)
 * therefore got the same cache entry, and the result of the validation depended on which engine had validated the
 * code first: a code of version 2.0.0 was reported as unknown by the engine with version 2.0.0, because the engine
 * with version 1.0.0 had validated it before. With a terminology server and a cache folder, the engines don't share
 * the cache, but they share the folder: the results of the server are saved there, and loaded by the other engines.
 * The cache key of a Coding without a version therefore contains the version of the code system that the engine has.
 *
 * @see <a href="https://github.com/ahdis/matchbox/issues/721">Terminology cache shared across validation engines leaks
 * results between IG versions</a>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Issue721Test {

	private static final String CS_URL = "http://matchbox.health/test/CodeSystem/issue721";
	private static final String OBSERVATION = "http://hl7.org/fhir/StructureDefinition/Observation";
	// in version 2.0.0 of the code system, but not in version 1.0.0
	private static final String CODE_V2_ONLY = "604";
	// in version 1.0.0 of the code system, but not in version 2.0.0
	private static final String CODE_V1_ONLY = "999";

	private static final String SAVED_BY_V1 = "Unknown code '604' (saved by the engine with version 1.0.0)";

	private final MatchboxEngine main;

	Issue721Test() throws Exception {
		this.main = new MatchboxEngine.MatchboxEngineBuilder().getEngineR4();
	}

	@Test
	void copiesHaveTheirOwnTerminologyCache() throws Exception {
		final MatchboxEngine copy = new MatchboxEngine(this.main);
		assertNotSame(this.main.getContext().getTxCache(), copy.getContext().getTxCache());
	}

	/**
	 * The terminology cache of a copy is in memory only, also if the original keeps its cache in a folder: a copy is
	 * like a new context, the caller chooses the folder of the copy (as matchbox-server does).
	 */
	@Test
	void copiesHaveAMemoryOnlyTerminologyCache(final @TempDir Path folder) throws Exception {
		final MatchboxEngine withFolder = new MatchboxEngine(this.main);
		withFolder.useTxCacheFolder(folder.toString());
		final MatchboxEngine copy = new MatchboxEngine(withFolder);
		assertNotSame(withFolder.getContext().getTxCache(), copy.getContext().getTxCache());
		assertNull(copy.getContext().getTxCache().getFolder());
	}

	/**
	 * The engines have the content of the code system: since org.hl7.fhir.core 7.0.11 the cache key contains a hash of
	 * it, which would tell the versions apart also in a shared cache. That the copies have their own cache is tested
	 * by {@link #copiesHaveTheirOwnTerminologyCache()}.
	 */
	@Test
	void codeIsValidatedWithTheCodeSystemVersionOfTheEngine() throws Exception {
		final MatchboxEngine engineV1 = this.engineWithCodeSystem("1.0.0", "152", "032", CODE_V1_ONLY);
		final MatchboxEngine engineV2 = this.engineWithCodeSystem("2.0.0", "152", "032", CODE_V2_ONLY);

		// the order of the issue: the engine with version 1.0.0 first
		assertUnknownCode(engineV1, CODE_V2_ONLY);
		assertValid(engineV2, CODE_V2_ONLY);

		// and the other way round
		assertValid(engineV1, CODE_V1_ONLY);
		assertUnknownCode(engineV2, CODE_V1_ONLY);
	}

	/**
	 * A result that the engine with version 1.0.0 got from a terminology server is saved in the cache folder, which the
	 * engines share. The engine with version 2.0.0 loads the folder, and must not take the result for its own.
	 * <p>
	 * The engines have the code system without its content (the terminology server has it): since org.hl7.fhir.core
	 * 7.0.11 the cache key contains a hash of the content of a code system that is here, which tells the versions apart
	 * too, but not of one whose content isn't.
	 */
	@Test
	void savedResultsOfAnotherCodeSystemVersionAreNotUsed(final @TempDir Path folder) throws Exception {
		final ValidationOptions options = ValidationOptions.defaults();
		final Coding coding = new Coding(CS_URL, CODE_V2_ONLY, null);

		final MatchboxEngine engineV1 = this.engineWithCodeSystemWithoutContent("1.0.0");
		engineV1.useTxCacheFolder(folder.toString());
		final SimpleWorkerContext contextV1 = engineV1.getContext();
		final TerminologyCache cacheV1 = contextV1.getTxCache();
		// what the engine caches when the terminology server answers, under the key the engine uses
		cacheV1.cacheValidation(
			cacheV1.generateValidationToken(options, contextV1.codingForCacheKey(coding), (ValueSet) null,
				contextV1.getExpansionParameters()),
			new ValidationResult(IssueSeverity.ERROR, SAVED_BY_V1, null),
			TerminologyCache.PERMANENT);
		cacheV1.save();
		assertEquals(SAVED_BY_V1, contextV1.validateCode(options, coding, null).getMessage());
		// another engine with the same version reads the saved result from the folder
		final MatchboxEngine otherV1 = this.engineWithCodeSystemWithoutContent("1.0.0");
		otherV1.useTxCacheFolder(folder.toString());
		assertEquals(SAVED_BY_V1, otherV1.getContext().validateCode(options, coding, null).getMessage());

		final MatchboxEngine engineV2 = this.engineWithCodeSystemWithoutContent("2.0.0");
		engineV2.useTxCacheFolder(folder.toString());
		final ValidationResult result = engineV2.getContext().validateCode(options, coding, null);
		assertNotEquals(SAVED_BY_V1, result.getMessage());
	}

	/**
	 * As {@link #savedResultsOfAnotherCodeSystemVersionAreNotUsed}, for a CodeableConcept with a Coding of the code system
	 * and one of a code system that the engines don't have.
	 */
	@Test
	void savedCodeableConceptResultsOfAnotherCodeSystemVersionAreNotUsed(final @TempDir Path folder) throws Exception {
		final ValidationOptions options = ValidationOptions.defaults();
		final CodeableConcept concept = new CodeableConcept();
		concept.addCoding(new Coding(CS_URL, CODE_V2_ONLY, null));
		concept.addCoding(new Coding("http://matchbox.health/test/CodeSystem/unknown", "x", null));

		final MatchboxEngine engineV1 = this.engineWithCodeSystemWithoutContent("1.0.0");
		engineV1.useTxCacheFolder(folder.toString());
		final SimpleWorkerContext contextV1 = engineV1.getContext();
		final TerminologyCache cacheV1 = contextV1.getTxCache();
		cacheV1.cacheValidation(
			cacheV1.generateValidationToken(options, contextV1.codeableConceptForCacheKey(concept), (ValueSet) null,
				contextV1.getExpansionParameters()),
			new ValidationResult(IssueSeverity.ERROR, SAVED_BY_V1, null),
			TerminologyCache.PERMANENT);
		cacheV1.save();
		assertEquals(SAVED_BY_V1, contextV1.validateCode(options, concept, null).getMessage());
		assertFalse(concept.getCodingList().get(0).hasVersion(), "the key is made of a copy");

		final MatchboxEngine engineV2 = this.engineWithCodeSystemWithoutContent("2.0.0");
		engineV2.useTxCacheFolder(folder.toString());
		final ValidationResult result = engineV2.getContext().validateCode(options, concept, null);
		assertNotEquals(SAVED_BY_V1, result.getMessage());
	}

	/**
	 * The result of a subsumption test that a terminology server gave the engine with version 1.0.0 is saved in the
	 * cache folder. The engine with version 2.0.0, in which 032 isn't a child of 152, must not use it. The engines have
	 * the code system without its content, see {@link #savedResultsOfAnotherCodeSystemVersionAreNotUsed}.
	 */
	@Test
	void savedSubsumptionOfAnotherCodeSystemVersionIsNotUsed(final @TempDir Path folder) throws Exception {
		final ValidationOptions options = ValidationOptions.defaults();
		final Coding parent = new Coding(CS_URL, "152", null);
		final Coding child = new Coding(CS_URL, "032", null);

		final MatchboxEngine engineV1 = this.engineWithCodeSystemWithoutContent("1.0.0");
		engineV1.useTxCacheFolder(folder.toString());
		final SimpleWorkerContext contextV1 = engineV1.getContext();
		final TerminologyCache cacheV1 = contextV1.getTxCache();
		// what the engine caches when the terminology server answers, under the key the engine uses
		cacheV1.cacheSubsumes(
			cacheV1.generateSubsumesToken(options, contextV1.codingForCacheKey(parent), contextV1.codingForCacheKey(child),
				contextV1.getExpansionParameters()),
			true, true);
		cacheV1.save();
		assertEquals(Boolean.TRUE, contextV1.subsumes(options, parent, child));
		// another engine with the same version reads the saved result from the folder
		final MatchboxEngine otherV1 = this.engineWithCodeSystemWithoutContent("1.0.0");
		otherV1.useTxCacheFolder(folder.toString());
		assertEquals(Boolean.TRUE, otherV1.getContext().subsumes(options, parent, child));

		final MatchboxEngine engineV2 = this.engineWithCodeSystemWithoutContent("2.0.0");
		engineV2.useTxCacheFolder(folder.toString());
		assertNotEquals(Boolean.TRUE, engineV2.getContext().subsumes(options, parent, child));
	}

	/**
	 * The subsumption test of an engine with the content of the code system: the engine with a version of the code
	 * system in which 032 is not a child of 152 must not use the saved result of the other one. Since org.hl7.fhir.core
	 * 7.0.11 the cache key also contains a hash of the content, which tells the versions apart too.
	 */
	@Test
	void savedSubsumptionOfAnotherCodeSystemContentIsNotUsed(final @TempDir Path folder) throws Exception {
		final ValidationOptions options = ValidationOptions.defaults();
		final Coding parent = new Coding(CS_URL, "152", null);
		final Coding child = new Coding(CS_URL, "032", null);

		final MatchboxEngine engineV1 = this.engineWithHierarchy("1.0.0", true);
		engineV1.useTxCacheFolder(folder.toString());
		assertEquals(Boolean.TRUE, engineV1.getContext().subsumes(options, parent, child));
		engineV1.getContext().getTxCache().save();

		final MatchboxEngine engineV2 = this.engineWithHierarchy("2.0.0", false);
		engineV2.useTxCacheFolder(folder.toString());
		assertEquals(Boolean.FALSE, engineV2.getContext().subsumes(options, parent, child));
	}

	private MatchboxEngine engineWithHierarchy(final String version, final boolean nested) throws Exception {
		final CodeSystem cs = new CodeSystem();
		cs.setId("issue721");
		cs.setUrl(CS_URL);
		cs.setVersion(version);
		cs.setStatus(Enumerations.PublicationStatus.ACTIVE);
		cs.setContent(Enumerations.CodeSystemContentMode.COMPLETE);
		cs.setHierarchyMeaning(CodeSystem.CodeSystemHierarchyMeaning.ISA);
		final CodeSystem.ConceptDefinitionComponent parent = cs.addConcept().setCode("152").setDisplay("Code 152");
		if (nested) {
			parent.addConcept().setCode("032").setDisplay("Code 032");
		} else {
			cs.addConcept().setCode("032").setDisplay("Code 032");
		}
		final MatchboxEngine engine = new MatchboxEngine(this.main);
		engine.getContext().cacheResource(cs);
		return engine;
	}

	private MatchboxEngine engineWithCodeSystem(final String version, final String... codes) throws Exception {
		final CodeSystem cs = new CodeSystem();
		cs.setId("issue721");
		cs.setUrl(CS_URL);
		cs.setVersion(version);
		cs.setStatus(Enumerations.PublicationStatus.ACTIVE);
		cs.setContent(Enumerations.CodeSystemContentMode.COMPLETE);
		for (final String code : codes) {
			cs.addConcept().setCode(code).setDisplay("Code " + code);
		}
		final MatchboxEngine engine = new MatchboxEngine(this.main);
		engine.getContext().cacheResource(cs);
		return engine;
	}

	/**
	 * An engine with the code system without its content, as if the terminology server had it.
	 */
	private MatchboxEngine engineWithCodeSystemWithoutContent(final String version) throws Exception {
		final CodeSystem cs = new CodeSystem();
		cs.setId("issue721");
		cs.setUrl(CS_URL);
		cs.setVersion(version);
		cs.setStatus(Enumerations.PublicationStatus.ACTIVE);
		cs.setContent(Enumerations.CodeSystemContentMode.NOTPRESENT);
		final MatchboxEngine engine = new MatchboxEngine(this.main);
		engine.getContext().cacheResource(cs);
		return engine;
	}

	private static List<OperationOutcome.OperationOutcomeIssueComponent> validate(final MatchboxEngine engine,
																											final String code) throws Exception {
		final Observation observation = new Observation();
		observation.setStatus(Observation.ObservationStatus.FINAL);
		// a Coding without a version, as in the issue
		observation.getCode().addCoding().setSystem(CS_URL).setCode(code);
		final OperationOutcome outcome = engine.validate(observation, OBSERVATION);
		return outcome.getIssue().stream()
			.filter(issue -> issue.getSeverity() == OperationOutcome.IssueSeverity.ERROR
				|| issue.getSeverity() == OperationOutcome.IssueSeverity.FATAL)
			.collect(Collectors.toList());
	}

	private static void assertValid(final MatchboxEngine engine, final String code) throws Exception {
		final var errors = validate(engine, code);
		assertEquals(0, errors.size(), () -> "Expected code " + code + " to be valid, but got: " + messages(errors));
	}

	private static void assertUnknownCode(final MatchboxEngine engine, final String code) throws Exception {
		final var errors = validate(engine, code);
		assertFalse(errors.isEmpty(), "Expected code " + code + " to be unknown");
		assertTrue(errors.stream().anyMatch(issue -> issue.getDetails().getText().contains("Unknown code '" + code + "'")),
			() -> "Expected an unknown code error for " + code + ", but got: " + messages(errors));
	}

	private static String messages(final List<OperationOutcome.OperationOutcomeIssueComponent> issues) {
		return issues.stream().map(issue -> issue.getDetails().getText())
			.collect(Collectors.joining("; "));
	}
}
