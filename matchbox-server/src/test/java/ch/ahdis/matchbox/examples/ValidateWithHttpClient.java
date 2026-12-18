package ch.ahdis.matchbox.examples;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.OperationOutcome;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

/**
 * Example: validate a FHIR resource with matchbox-server from Java, with the HTTP client of the JDK and HAPI FHIR
 * (ca.uhn.hapi.fhir:hapi-fhir-structures-r4) to parse the result. It is the example of the how-to "Validate resources"
 * (docs/how-to/validate-resources.md); MatchboxApiR4Test runs it against the test server.
 * <p>
 * Run it against the public test server: {@code ValidateWithHttpClient [fhirBase]}.
 */
public final class ValidateWithHttpClient {

	private ValidateWithHttpClient() {
	}

	/**
	 * Posts the resource to {@code [fhirBase]/$validate} and returns the OperationOutcome of the validation.
	 *
	 * @param fhirBase the FHIR base of matchbox-server, e.g. https://test.ahdis.ch/matchboxv3/fhir
	 * @param resource the resource to validate, in JSON
	 * @param profile  the canonical URL of the profile to validate against
	 */
	public static OperationOutcome validate(final HttpClient httpClient,
														 final String fhirBase,
														 final String resource,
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

	public static void main(final String[] args) throws Exception {
		final String fhirBase = args.length > 0 ? args[0] : "https://test.ahdis.ch/matchboxv3/fhir";
		final HttpClient httpClient = HttpClient.newHttpClient();

		// Patient.name must be a list, not an object
		final String patient = """
			{"resourceType": "Patient", "name": {"family": "Test"}}
			""";
		final OperationOutcome outcome = validate(httpClient, fhirBase, patient,
															 "http://hl7.org/fhir/StructureDefinition/Patient");

		for (final var issue : outcome.getIssue()) {
			System.out.println(issue.getSeverity() + ": " + issue.getDiagnostics());
		}
	}
}
