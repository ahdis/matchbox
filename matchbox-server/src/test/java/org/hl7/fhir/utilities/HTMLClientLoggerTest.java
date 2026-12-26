package org.hl7.fhir.utilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The matchbox rewrite of the HTML log of the terminology requests (it replaces the core class of the same name).
 */
class HTMLClientLoggerTest {

	private static final String VS_VALIDATE_CODE = """
		{"resourceType":"Parameters","parameter":[
		  {"name":"url","valueUri":"http://matchbox.health/test/ValueSet/vs"},
		  {"name":"coding","valueCoding":{"system":"http://matchbox.health/test/CodeSystem/cs","code":"a<b"}}]}""";

	private static final String CS_VALIDATE_CODE = """
		{"resourceType":"Parameters","parameter":[
		  {"name":"codeableConcept","valueCodeableConcept":{"coding":[{"system":"http://loinc.org","code":"1234-5"}]}}]}""";

	@Test
	void requestsWithTheirOutcomesHeaderOnceAndSummaries(final @TempDir Path folder) throws Exception {
		final Path file = folder.resolve("txlog.html");
		try (HTMLClientLogger logger = new HTMLClientLogger(file.toString())) {
			final String metadata = logger.logRequest("GET", "http://tx.example/r4/metadata",
				List.of("Accept: application/fhir+json", "Authorization: Bearer secret-token"), null);
			logger.logResponse(metadata, "200", List.of(), "{}".getBytes(StandardCharsets.UTF_8), 10);

			final String vs = logger.logRequest("POST", "http://tx.example/r4/ValueSet/$validate-code", List.of(),
				VS_VALIDATE_CODE.getBytes(StandardCharsets.UTF_8));
			logger.logResponse(vs, "200", List.of(), "{}".getBytes(StandardCharsets.UTF_8), 20);
			final String cs = logger.logRequest("POST", "http://tx.example/r4/CodeSystem/$validate-code", List.of(),
				CS_VALIDATE_CODE.getBytes(StandardCharsets.UTF_8));
			logger.logFailure(cs, "connection refused", 5);
		}
		final String html = Files.readString(file);

		assertEquals(1, count(html, "prism.min.js\""), "the scripts once");
		assertTrue(html.contains("<strong>CapabilityStatement</strong>"));
		// the value of the url parameter, escaped
		assertTrue(html.contains("http://matchbox.health/test/CodeSystem/cs#a&lt;b in http://matchbox.health/test/ValueSet/vs"), html);
		assertTrue(html.contains("<strong>CodeSystem $validate-code</strong> http://loinc.org#1234-5"), html);
		assertTrue(html.contains("No Response"));
		// the secret is masked
		assertFalse(html.contains("secret-token"));
		assertTrue(html.contains("Authorization: xxxxxxxxxxxxxxxx"));
		// the scripts come with the first outcome, after the first request
		assertTrue(html.indexOf("metadata HTTP/1.1") < html.indexOf("prism.min.js"));
		// each request is followed by its own outcome
		assertTrue(html.indexOf("ValueSet/$validate-code HTTP/1.1") < html.indexOf("CodeSystem/$validate-code HTTP/1.1"));
		assertTrue(html.indexOf("CodeSystem/$validate-code HTTP/1.1") < html.indexOf("No Response"));
	}

	/**
	 * The summary is made of the whole request, although only the start of a large body is written.
	 */
	@Test
	void summaryOfALargeRequest(final @TempDir Path folder) throws Exception {
		final Path file = folder.resolve("txlog.html");
		final String padding = "x".repeat(200000);
		final String body = """
			{"resourceType":"Parameters","parameter":[
			  {"name":"valueSet","resource":{"resourceType":"ValueSet","url":"http://matchbox.health/test/ValueSet/large","description":"%s"}},
			  {"name":"coding","valueCoding":{"system":"http://matchbox.health/test/CodeSystem/cs","code":"c"}}]}"""
			.formatted(padding);
		try (HTMLClientLogger logger = new HTMLClientLogger(file.toString())) {
			final String id = logger.logRequest("POST", "http://tx.example/r4/ValueSet/$validate-code", List.of(),
				body.getBytes(StandardCharsets.UTF_8));
			logger.logResponse(id, "200", List.of(), null, 1);
		}
		final String html = Files.readString(file);
		assertTrue(html.contains("http://matchbox.health/test/CodeSystem/cs#c in http://matchbox.health/test/ValueSet/large"));
		assertFalse(html.contains(padding));
	}

	private static int count(final String text, final String part) {
		int n = 0;
		for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
			n++;
		}
		return n;
	}
}
