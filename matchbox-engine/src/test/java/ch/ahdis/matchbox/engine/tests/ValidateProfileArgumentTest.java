package ch.ahdis.matchbox.engine.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import ch.ahdis.matchbox.engine.MatchboxEngine;

/**
 * {@code MatchboxEngine.validate()} without a profile validates against the resource type only; the log line after the
 * validation dereferenced the profile and threw a NullPointerException. An unknown profile threw a NullPointerException
 * too, before the validation.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ValidateProfileArgumentTest {

	private static final String PATIENT = "{\"resourceType\":\"Patient\",\"gender\":\"female\"}";
	private static final String INVALID_PATIENT = "{\"resourceType\":\"Patient\",\"gender\":\"woman\"}";

	private final MatchboxEngine engine;

	ValidateProfileArgumentTest() throws Exception {
		this.engine = new MatchboxEngine.MatchboxEngineBuilder().getEngineR4();
	}

	@Test
	void validateWithoutProfile() throws Exception {
		assertEquals(0, errors(this.engine.validate(stream(PATIENT), FhirFormat.JSON, null)));
		assertTrue(errors(this.engine.validate(stream(INVALID_PATIENT), FhirFormat.JSON, null)) > 0,
			"the gender code isn't in the required value set of the resource type");
	}

	@Test
	void validateResourceWithoutProfile() throws Exception {
		final Patient patient = new Patient();
		patient.setGender(org.hl7.fhir.r4.model.Enumerations.AdministrativeGender.FEMALE);
		assertEquals(0, errors(this.engine.validate(patient, null)));
	}

	@Test
	void validateWithUnknownProfile() {
		final String url = "http://matchbox.health/test/StructureDefinition/unknown";
		final FHIRException e = assertThrows(FHIRException.class,
			() -> this.engine.validate(stream(PATIENT), FhirFormat.JSON, url));
		assertTrue(e.getMessage().contains(url), e.getMessage());
	}

	private static ByteArrayInputStream stream(final String resource) {
		return new ByteArrayInputStream(resource.getBytes(StandardCharsets.UTF_8));
	}

	private static long errors(final OperationOutcome outcome) {
		return outcome.getIssue().stream()
			.filter(issue -> issue.getSeverity() == OperationOutcome.IssueSeverity.ERROR
				|| issue.getSeverity() == OperationOutcome.IssueSeverity.FATAL)
			.count();
	}
}
