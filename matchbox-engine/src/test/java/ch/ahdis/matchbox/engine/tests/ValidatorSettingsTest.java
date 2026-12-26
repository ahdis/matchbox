package ch.ahdis.matchbox.engine.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.validation.ValidatorSettings;
import org.hl7.fhir.validation.service.model.InstanceValidatorParameters;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.jspecify.annotations.Nullable;

import ch.ahdis.matchbox.engine.MatchboxEngine;

/**
 * Since org.hl7.fhir.core 7.0.11 a validator has no settings of its own: they're passed to each validation in a
 * ValidationFrame. The settings that matchbox adds or reads there.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ValidatorSettingsTest {

	private static final String OBSERVATION = "http://hl7.org/fhir/StructureDefinition/Observation";
	private static final String EXAMPLE_REFERENCE = "http://example.org/fhir/Patient/1";

	private final MatchboxEngine main;

	ValidatorSettingsTest() throws Exception {
		this.main = new MatchboxEngine.MatchboxEngineBuilder().getEngineR4();
	}

	/**
	 * With allowExampleUrls, the ValidationPolicyAdvisor of matchbox doesn't check a reference to an example URL: the
	 * validator doesn't try to fetch it. The advisor reads the setting from the ValidationContext that the validator
	 * passes as the appContext, which the validator only does for a Reference with the matchbox patch of
	 * InstanceValidator (policyForReference). Without it, the validator fetches the URL (and accepts that it can't be
	 * resolved, so the outcome doesn't show the difference).
	 */
	@Test
	void referenceToAnExampleUrlIsNotFetchedWithAllowExampleUrls() throws Exception {
		final RecordingEngine engine = new RecordingEngine(this.main);
		engine.getDefaultInstanceValidatorParameters().setAllowExampleUrls(true);
		final var issues = referenceIssues(engine.validate(observationReferringTo(EXAMPLE_REFERENCE), OBSERVATION));
		assertTrue(issues.isEmpty(), () -> "Expected no issue for the reference, but got: " + issues);
		assertFalse(engine.fetched.contains(EXAMPLE_REFERENCE), () -> "Fetched: " + engine.fetched);
	}

	/**
	 * Without allowExampleUrls, the reference to an example URL is checked: the validator tries to fetch it.
	 */
	@Test
	void referenceToAnExampleUrlIsFetchedWithoutAllowExampleUrls() throws Exception {
		final RecordingEngine engine = new RecordingEngine(this.main);
		engine.getDefaultInstanceValidatorParameters().setAllowExampleUrls(false);
		engine.validate(observationReferringTo(EXAMPLE_REFERENCE), OBSERVATION);
		assertTrue(engine.fetched.contains(EXAMPLE_REFERENCE), () -> "Fetched: " + engine.fetched);
	}

	/**
	 * An engine that records the URLs the validator asks it to fetch, and finds none of them.
	 */
	private static class RecordingEngine extends MatchboxEngine {
		private final List<String> fetched = new ArrayList<>();

		RecordingEngine(final MatchboxEngine other) throws Exception {
			super(other);
		}

		@Override
		public @Nullable Element fetch(final @Nullable IResourceValidator validator, final @Nullable Object appContext,
												 final String url) {
			this.fetched.add(url);
			return null;
		}
	}

	/**
	 * The extensions of the parameters of a validation, and those the engine allows.
	 */
	@Test
	void extensionsOfTheParametersAndOfTheEngine() throws Exception {
		final MatchboxEngine engine = new MatchboxEngine(this.main);
		engine.setAnyExtensionsAllowed(false);
		engine.getExtensionDomains().clear();
		engine.getExtensionDomains().add("http://matchbox.health/engine");

		final InstanceValidatorParameters parameters = new InstanceValidatorParameters();
		parameters.getExtensions().add("http://matchbox.health/parameters");
		final ValidatorSettings settings = engine.getValidatorSettings(parameters);
		assertFalse(settings.isAnyExtensionsAllowed());
		assertEquals(List.of("http://matchbox.health/parameters", "http://matchbox.health/engine"),
						 settings.getExtensionDomains());

		parameters.getExtensions().add("any");
		assertTrue(engine.getValidatorSettings(parameters).isAnyExtensionsAllowed());

		engine.setAnyExtensionsAllowed(true);
		assertTrue(engine.getValidatorSettings(new InstanceValidatorParameters()).isAnyExtensionsAllowed());
	}

	private static Observation observationReferringTo(final String reference) {
		final Observation observation = new Observation();
		observation.setStatus(Observation.ObservationStatus.FINAL);
		observation.getCode().setText("test");
		observation.getSubject().setReference(reference);
		return observation;
	}

	/**
	 * The issues about Observation.subject, all severities.
	 */
	private static List<String> referenceIssues(final OperationOutcome outcome) {
		return outcome.getIssue().stream()
			.filter(issue -> issue.getExpression().stream().anyMatch(e -> e.getValue().startsWith("Observation.subject")))
			.map(issue -> issue.getSeverity() + ": " + issue.getDetails().getText())
			.collect(Collectors.toList());
	}
}
