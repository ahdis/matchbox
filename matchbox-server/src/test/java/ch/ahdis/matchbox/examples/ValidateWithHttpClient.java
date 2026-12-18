package ch.ahdis.matchbox.examples;

// --8<-- [start:imports]
import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.OperationOutcome;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
// --8<-- [end:imports]

/**
 * Example: validate a FHIR resource with matchbox-server from Java, with the HTTP client of the JDK and HAPI FHIR
 * (ca.uhn.hapi.fhir:hapi-fhir-structures-r4) to parse the result. The how-to "Validate resources"
 * (docs/how-to/validate-resources.md) includes its code from the sections marked with --8<--, and
 * MatchboxApiR4Test runs it against the test server.
 * <p>
 * {@link #main} validates a Patient with the public test server.
 */
public final class ValidateWithHttpClient {

	private ValidateWithHttpClient() {
	}

	/**
	 * Posts the resource to {@code [fhirBase]/$validate} and returns the OperationOutcome of the validation.
	 *
	 * @param httpClient the HTTP client
	 * @param fhirBase   the FHIR base of matchbox-server, e.g. https://test.ahdis.ch/matchboxv3/fhir
	 * @param resource   the resource to validate, in JSON
	 * @param profile    the canonical URL of the profile to validate against
	 * @return the OperationOutcome; the resource is valid if it has no issue with the severity error or fatal
	 * @throws IOException if the server answers with another status than 200
	 */
	// --8<-- [start:validate]
	public static OperationOutcome validate(final HttpClient httpClient, final String fhirBase, final String resource,
			final String profile) throws IOException, InterruptedException {
		final URI uri = URI.create(fhirBase + "/$validate?profile=" + URLEncoder.encode(profile, StandardCharsets.UTF_8));
		final HttpRequest request = HttpRequest.newBuilder(uri)
			.header("Content-Type", "application/fhir+json")
			.header("Accept", "application/fhir+json")
			.POST(HttpRequest.BodyPublishers.ofString(resource))
			.build();
		final HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() != 200) {
			throw new IOException("$validate failed with HTTP " + response.statusCode() + ": " + response.body());
		}
		return FhirContext.forR4Cached().newJsonParser().parseResource(OperationOutcome.class, response.body());
	}
	// --8<-- [end:validate]

	public static void main(final String[] args) throws Exception {
		// --8<-- [start:main]
		final String fhirBase = "https://test.ahdis.ch/matchboxv3/fhir";
		// Patient.name must be a list, not an object: the validation reports an error
		final String patient = """
			{"resourceType": "Patient", "name": {"family": "Test"}}
			""";
		final OperationOutcome outcome = validate(HttpClient.newHttpClient(), fhirBase, patient,
			"http://hl7.org/fhir/StructureDefinition/Patient");
		for (final var issue : outcome.getIssue()) {
			System.out.println(issue.getSeverity() + ": " + issue.getDiagnostics());
		}
		// --8<-- [end:main]
	}
}
