package ch.ahdis.matchbox.engine.tests;

import org.hl7.fhir.model.utilities.formats.FhirFormat;
import ch.ahdis.matchbox.engine.MatchboxEngine;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.model.utilities.EOperationOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A test bench to test the validation of R4 resources.
 *
 * @author Quentin Ligier
 **/
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class R4ValidationTests {
	private static final Logger log = LoggerFactory.getLogger(R4ValidationTests.class);
	private final MatchboxEngine engine;
	private final String careplanRaw;
	private final String measureRaw;
	private final String relatedPerson;

	public R4ValidationTests() throws IOException, URISyntaxException {
		this.engine = this.getEngine();
		//this.engine.setTerminologyServer("http://tx.fhir.org", null, FhirPublication.R4);
		this.careplanRaw = this.loadSample("careplan.xml");
		this.measureRaw = this.loadSample("measure.xml");
		this.relatedPerson = this.loadSample("RelatedPerson-BiologicalFather.json");
	}

	@BeforeEach
	void resetEngine() {
		this.engine.setAnyExtensionsAllowed(false);
		this.engine.setExtensionDomains(List.of());
	}

	/**
	 * Test the validation of a code from a value set defined with simple includes.
	 *
	 * http://hl7.org/fhir/R4/careplan.html
	 * http://hl7.org/fhir/R4/valueset-care-plan-intent.html
	 */
	@Test
	void testValueSetWithSimpleInclude() throws Exception {
		final String validCareplan = this.careplanRaw.replace("{{INTENT}}", "plan");
		this.expectValid(validCareplan, FhirFormat.XML, "http://hl7.org/fhir/StructureDefinition/CarePlan");

		final String invalidCareplan = this.careplanRaw.replace("{{INTENT}}", "non-existent-code");
		final var errors = this.expectInvalid(invalidCareplan, FhirFormat.XML, "http://hl7" +
			".org/fhir/StructureDefinition/CarePlan");
		assertTrue(errors.get(0).getDetails().getText().startsWith("The value provided ('non-existent-code') is not " +
																						  "in the value set 'Care Plan Intent' (http://hl7.org/fhir/ValueSet/care-plan-intent|4.0.1)") || errors.get(1).getDetails().getText().startsWith("The value provided ('non-existent-code') is not " +
																								  "in the value set 'Care Plan Intent' (http://hl7.org/fhir/ValueSet/care-plan-intent|4.0.1)" ));
	}

	/**
	 * Test the validation of a code from a value set defined with all the codes from a code system.
	 *
	 * http://hl7.org/fhir/R4/measure.html
	 * http://hl7.org/fhir/R4/valueset-publication-status.html
	 */
	@Test
	void testValueSetWithAllFromCodeSystem() throws Exception {
		final String validMeasure = this.measureRaw.replace("{{STATUS}}", "active");
		this.expectValid(validMeasure, FhirFormat.XML, "http://hl7.org/fhir/StructureDefinition/Measure");

		final String invalidMeasure = this.measureRaw.replace("{{STATUS}}", "non-existent-code");
		final var errors = this.expectInvalid(invalidMeasure, FhirFormat.XML, "http://hl7.org/fhir/StructureDefinition/Measure");
		assertEquals(2, errors.size());
 		assertTrue(errors.get(0).getDetails().getText().startsWith("The value provided ('non-existent-code') is not " +
																						  "in the value set 'PublicationStatus'") || errors.get(1).getDetails().getText().startsWith("The value provided ('non-existent-code') is not " +
																								  "in the value set 'PublicationStatus'"));
	}

	/**
	 * Test that errors can be ignored
	 *
	 */
	@Test
	void testIgnoreErrors() throws Exception {
		final var errors = this.expectInvalid(this.relatedPerson, FhirFormat.JSON, "http://hl7.org/fhir/StructureDefinition/RelatedPerson");
		assertEquals(1, errors.size());
		// patient-birthPlace has 'Patient' as its only context, so it is not allowed on a RelatedPerson. It replaced
		// patient-citizenship in this test, whose context was widened to Patient|RelatedPerson|Person in
		// hl7.fhir.uv.extensions 5.4.1.
		// Since core 6.9.1, extensionUrlVersioned includes version, so message text includes "v4.0.1"
		assertTrue(errors.get(0).getDetails().getText().startsWith("The extension http://hl7.org/fhir/StructureDefinition/patient-birthPlace"));
		engine.addSuppressedError("Extension_EXTP_Context_Wrong", "RelatedPerson");
 		expectValid(this.relatedPerson, FhirFormat.JSON, "http://hl7.org/fhir/StructureDefinition/RelatedPerson");
	}

	/**
	 * Test the validation of a code from a value set that expands urn:ietf:bcp:13.
	 *
	 * http://hl7.org/fhir/R4/binary.html
	 * http://hl7.org/fhir/R4/valueset-mimetypes.html
	 */
	@Test
//	@Disabled(value = "No offline expansion yet")
	void testCodeCorrect() throws Exception {
		final String validBinary = this.loadSample("code-correct.xml");
		this.expectValid(validBinary, FhirFormat.XML, "http://hl7.org/fhir/StructureDefinition/Basic");
	}

	/**
	 * Test the validation of a code from a value set that expands urn:ietf:bcp:13.
	 *
	 * Disabled: the offline validator isn't able to expand urn:ietf:bcp:13.
	 *
	 * http://hl7.org/fhir/R4/binary.html
	 * http://hl7.org/fhir/R4/valueset-mimetypes.html
	 */
	@Test
	@Disabled(value = "No offline expansion yet")
	void testValueSetWithIetfBcp13Expansion() throws Exception {
		final String binaryRaw = this.loadSample("binary.xml");

		final String validBinary = binaryRaw.replace("{{CONTENTTYPE}}", "application/pdf");
		this.expectValid(validBinary, FhirFormat.XML, "http://hl7.org/fhir/StructureDefinition/Binary");
	}

	/**
	 * Test the validation of a UCUM code.
	 */
	@Test
//	@Disabled(value = "No offline expansion yet")
	void testValueSetWithUcumCodes() throws Exception {
		final String observationRaw = this.loadSample("observation.xml");

		final String validObservation = observationRaw.replace("{{UNIT}}", "min");
		this.expectValid(validObservation, FhirFormat.XML, "http://hl7.org/fhir/StructureDefinition/Observation");

		//final String invalidObservation = observationRaw.replace("{{UNIT}}", "non-existent-code");
		//final var errors = this.expectInvalid(invalidObservation, FhirFormat.XML, "http://hl7.org/fhir/StructureDefinition/Observation");
		//assertEquals(1, errors.size());
	}

	/**
	 * We validate a Patient resource with a CH Core extension that isn't known by the validator.
	 * By default, this should be rejected (anyExtensionsAllowed = false and extensionDomains = []).
	 */
	@Test
	void testUnknownExtensionIsRejectedByDefault() throws Exception {
		final String resourceWithUnknownExtension = this.loadSample("patient-with-extension.json");
		this.expectInvalid(resourceWithUnknownExtension, FhirFormat.JSON, "http://hl7" +
			".org/fhir/StructureDefinition/Patient");
	}

	/**
	 * The same Patient should be valid with anyExtensionsAllowed = true.
	 */
	@Test
	void testUnknownExtensionCanBeAcceptedWithAny() throws Exception {
		this.engine.setAnyExtensionsAllowed(true);
		final String resourceWithUnknownExtension = this.loadSample("patient-with-extension.json");
		this.expectValid(resourceWithUnknownExtension, FhirFormat.JSON, "http://hl7.org/fhir/StructureDefinition/Patient");
	}

	@Test
	void testFhirPathDataAbsentReason() throws FHIRException, IOException {
		String patient = """
			{
			  "resourceType": "Patient",
			  "identifier": [
			    {
			      "system": "urn:oid:2.16.756.5.32",
			      "value": "7561234567866"
			    }
			  ],
			  "name": [
			    {
			      "_family": {
			        "extension": [
			          {
			            "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason",
			            "valueCode": "unknown"
			          }
			        ]
			      },
			      "_given": [
			        {
			          "extension": [
			            {
			              "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason",
			              "valueCode": "unknown"
			            }
			          ]
			        }
			      ]
			    }
			  ]
			}
			""";
		String expression = "name.where(" +
			"(given.hasValue() and (''+given.first()).length() = 1 " +
			"or given.hasValue().not() and given.extension.where(url='http://hl7.org/fhir/StructureDefinition/data-absent-reason').exists()) " +
			"and " +
			"(family.hasValue() and (''+family.first()).length() = 1 " +
			"or family.hasValue().not() and family.extension.where(url='http://hl7.org/fhir/StructureDefinition/data-absent-reason').exists())" +
			")";

		// Patient with data-absent-reason extensions only (no primitive values)
		String result = this.engine.evaluateFhirPath(patient, true, expression);
		log.info("FHIRPath result (data-absent-reason patient): '{}'", result);
		assertFalse(result.isEmpty(), "Expected data-absent-reason patient to match");

		// Patient with actual name values
		String patientWithValues = """
			{
			  "resourceType": "Patient",
			  "name": [
			    {
			      "family": "M",
			      "given": ["A"]
			    }
			  ]
			}
			""";
		String resultWithValues = this.engine.evaluateFhirPath(patientWithValues, true, expression);
		log.info("FHIRPath result (patient with values): '{}'", resultWithValues);
		assertFalse(resultWithValues.isEmpty(), "Expected patient with name values to match");

		// Patient with empty string values (should NOT match - no value and no data-absent-reason)
		String patientNoName = """
			{
			  "resourceType": "Patient",
			  "name": [
			    {
			      "use": "official"
			    }
			  ]
			}
			""";
		String resultNoName = this.engine.evaluateFhirPath(patientNoName, true, expression);
		log.info("FHIRPath result (patient without name): '{}'", resultNoName);
		assertTrue(resultNoName.isEmpty(), "Expected patient without name or data-absent-reason to NOT match");

		// Patient with actual name values
		String patientWithMoreThanInitials = """
			{
			  "resourceType": "Patient",
			  "name": [
			    {
			      "family": "MA",
			      "given": ["A"]
			    }
			  ]
			}
			""";
		resultWithValues = this.engine.evaluateFhirPath(patientWithMoreThanInitials, true, expression);
		log.info("FHIRPath result (patient with with more than initials): '{}'", resultWithValues);
		assertTrue(resultWithValues.isEmpty(), "Expected patient without more than initials to NOT match");

	}

	/**
	 * The same Patient should be valid if we allow the specific domain of the extension.
	 * We test different inputs for the domain: from the exact extension URL, to the DNS name only.
	 */
	@ParameterizedTest
	@ValueSource(strings = {
		"http://fhir.ch/ig/ch-core/StructureDefinition/ch-core-patient-ech-11-placeoforigin",
		"http://fhir.ch/ig/ch-core/",
		"http://fhir.ch/",
		"http://fhir.ch",
	})
	void testUnknownExtensionCanBeAcceptedWithDomain(final String allowedDomain) throws Exception {
		this.engine.setExtensionDomains(List.of(allowedDomain));
		final String resourceWithUnknownExtension = this.loadSample("patient-with-extension.json");
		this.expectValid(resourceWithUnknownExtension, FhirFormat.JSON, "http://hl7.org/fhir/StructureDefinition/Patient");
	}

	@Test
	void testUnknownExtensionIsRejectedWithDifferentDomain() throws Exception {
		this.engine.setExtensionDomains(List.of("http://aoihafs.com"));
		final String resourceWithUnknownExtension = this.loadSample("patient-with-extension.json");
		this.expectInvalid(resourceWithUnknownExtension, FhirFormat.JSON, "http://hl7.org/fhir/StructureDefinition" +
			"/Patient");
	}

	/**
	 * Todo: test the validation of a code from a value set defined with 'concept is-a' filter from SNOMED CT.
	 */

	/**
	 * Todo: test the validation of a code from a value set defined with 'canonical =' filter from UCUM.
	 */

	List<OperationOutcome.OperationOutcomeIssueComponent> getValidationFailures(final OperationOutcome outcome) {
		return outcome.getIssue().stream()
			.filter(issue -> OperationOutcome.IssueSeverity.FATAL == issue.getSeverity() || OperationOutcome.IssueSeverity.ERROR == issue.getSeverity())
			.collect(Collectors.toList());
	}

	/**
	 * Initialize a R4 matchbox engine for the tests
	 */
	private MatchboxEngine getEngine() {
		MatchboxEngine.MatchboxEngineBuilder builder = new MatchboxEngine.MatchboxEngineBuilder();
		return builder.getEngineR4();
	}

	private void expectValid(final String resource,
									 final FhirFormat format,
									 final String profile) throws EOperationOutcome, IOException {
		final var response = this.engine.validate(new ByteArrayInputStream(resource.getBytes(StandardCharsets.UTF_8)),
																format,
																profile);
		final var errors = getValidationFailures(response);
		for (final var error : errors) {
			log.error(String.format("[%s][%s] %s",
											error.getSeverity().name(),
											error.getCode().name(),
											error.getDetails().getText()));
		}
		String responseInJson = new org.hl7.fhir.r4.formats.JsonParser().composeString(response);
		assertEquals(0, errors.size(),  "Validation Errors " + errors.size() + "\noutcome:\n" + responseInJson + "\nresource\n" + resource);
	}

	private List<OperationOutcome.OperationOutcomeIssueComponent> expectInvalid(final String resource,
																										 final FhirFormat format,
																										 final String profile) throws EOperationOutcome, IOException {
		final var response = this.engine.validate(new ByteArrayInputStream(resource.getBytes(StandardCharsets.UTF_8)),
																format,
																profile);
		final var errors = getValidationFailures(response);
		assertNotEquals(0, errors.size());
		return errors;
	}

	/**
	 * {@code resolve()} and {@code conformsTo()} in {@link MatchboxEngine#evaluateFhirPath}: the host services of the
	 * validator need a {@code ValidationContext}, which the evaluation didn't give them (NullPointerException).
	 */
	@Test
	void evaluateFhirPathWithResolveAndConformsTo() throws IOException {
		final String bundle = """
			{
			  "resourceType": "Bundle",
			  "type": "collection",
			  "entry": [
			    {
			      "fullUrl": "http://example.org/fhir/Observation/obs",
			      "resource": {
			        "resourceType": "Observation",
			        "id": "obs",
			        "status": "final",
			        "code": { "text": "test" },
			        "subject": { "reference": "Patient/pat" }
			      }
			    },
			    {
			      "fullUrl": "http://example.org/fhir/Patient/pat",
			      "resource": { "resourceType": "Patient", "id": "pat", "gender": "female" }
			    },
			    {
			      "fullUrl": "http://example.org/fhir/Observation/obs2",
			      "resource": {
			        "resourceType": "Observation",
			        "id": "obs2",
			        "contained": [ { "resourceType": "Patient", "id": "p", "gender": "male" } ],
			        "status": "final",
			        "code": { "text": "test" },
			        "subject": { "reference": "#p" }
			      }
			    }
			  ]
			}
			""";
		// a contained resource, found through the parents of the elements
		assertEquals("male",
						 this.engine.evaluateFhirPath(bundle, true, "Bundle.entry[2].resource.subject.resolve().gender"));
		assertEquals("female",
						 this.engine.evaluateFhirPath(bundle, true, "Bundle.entry[0].resource.subject.resolve().gender"));
		assertEquals("true", this.engine.evaluateFhirPath(bundle, true,
				"Bundle.entry[1].resource.conformsTo('http://hl7.org/fhir/StructureDefinition/Patient')"));
		assertEquals("false", this.engine.evaluateFhirPath(bundle, true,
				"Bundle.entry[1].resource.conformsTo('http://hl7.org/fhir/StructureDefinition/Practitioner')"));

		// conformsTo() validates with the settings of the engine: an extension of an allowed domain
		final String patient = """
			{
			  "resourceType": "Patient",
			  "extension": [ { "url": "http://matchbox.health/test/StructureDefinition/not-defined", "valueString": "x" } ]
			}
			""";
		final String conformsTo = "conformsTo('http://hl7.org/fhir/StructureDefinition/Patient')";
		assertEquals("false", this.engine.evaluateFhirPath(patient, true, conformsTo));
		this.engine.setExtensionDomains(List.of("http://matchbox.health/test"));
		assertEquals("true", this.engine.evaluateFhirPath(patient, true, conformsTo));
	}

	private String loadSample(final String filename) throws IOException {
		return new String(
			R4ValidationTests.class.getResourceAsStream("/r4-samples/" + filename).readAllBytes()
		);
	}

}
