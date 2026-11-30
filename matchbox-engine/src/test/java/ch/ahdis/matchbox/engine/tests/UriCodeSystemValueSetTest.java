package ch.ahdis.matchbox.engine.tests;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.hl7.fhir.model.core.CodeSystem;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.Enumerations;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.services.terminology.ValidationResult;
import org.hl7.fhir.utilities.validation.ValidationOptions;
import org.junit.jupiter.api.Test;

import ch.ahdis.matchbox.engine.MatchboxEngine;

/**
 * A value set that lists URIs as codes of {@code urn:ietf:rfc:3986} is valid: every URI is a code of that code
 * system, which has no list of concepts. org.hl7.fhir.core 7.0.7 reports such a value set as not valid ("The value
 * set includes the code '...', which is not in the code system 'urn:ietf:rfc:3986', so the value set can't be
 * expanded") when a code is not in the value set, as an error even for a preferred binding. This made
 * {@code conformsTo()} fail for the IHE MHD DocumentReference profiles, which bind {@code content.format} to the IHE
 * format codes (http://ihe.net/fhir/ihe.formatcode.fhir/ValueSet/formatcode).
 */
class UriCodeSystemValueSetTest {

	@Test
	void valueSetWithUriCodesIsValid() throws Exception {
		final MatchboxEngine engine = new MatchboxEngine.MatchboxEngineBuilder().getEngineR4();

		final CodeSystem formats = new CodeSystem();
		formats.setUrl("http://matchbox.health/test/CodeSystem/formats");
		formats.setStatus(Enumerations.PublicationStatus.ACTIVE);
		formats.setContent(Enumerations.CodeSystemContentMode.COMPLETE);
		formats.addConcept().setCode("pdf");
		formats.addConcept().setCode("other");
		engine.getContext().cacheResource(formats);

		final ValueSet valueSet = new ValueSet();
		valueSet.setUrl("http://matchbox.health/test/ValueSet/formats");
		valueSet.setStatus(Enumerations.PublicationStatus.ACTIVE);
		valueSet.getCompose().addInclude().setSystem("urn:ietf:rfc:3986")
			.addConcept().setCode("http://hl7.org/fhir/uv/ips/StructureDefinition/Bundle-uv-ips");
		valueSet.getCompose().addInclude().setSystem(formats.getUrl()).addConcept().setCode("pdf");

		final ValidationResult result = engine.getContext().validateCode(ValidationOptions.defaults(),
			new Coding(formats.getUrl(), "other", null), valueSet);

		assertFalse(result.isOk(), "the code is not in the value set");
		assertFalse(String.valueOf(result.getMessage()).contains("is not valid"), result.getMessage());
		assertFalse(result.getIssues().stream().anyMatch(i -> i.getDetails().getText().contains("is not valid")),
			result.getMessage());
	}
}
