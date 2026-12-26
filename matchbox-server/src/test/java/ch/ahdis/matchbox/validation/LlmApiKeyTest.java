package ch.ahdis.matchbox.validation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import ca.uhn.fhir.rest.server.servlet.ServletRequestDetails;

/**
 * The API key of the LLM of {@code $validate}: from the header or the parameter, and not in the recorded request
 * parameters (#746).
 */
class LlmApiKeyTest {

	@Test
	void theHeaderIsPreferredToTheParameter() {
		final var request = new MockHttpServletRequest();
		request.addParameter(ValidationProvider.PARAM_LLM_API_KEY, "from-the-parameter");
		request.addHeader(ValidationProvider.HEADER_LLM_API_KEY, "from-the-header");
		assertEquals("from-the-header", ValidationProvider.llmApiKey(request));
	}

	@Test
	void theParameterStillWorks() {
		final var request = new MockHttpServletRequest();
		request.addParameter(ValidationProvider.PARAM_LLM_API_KEY, "from-the-parameter");
		assertEquals("from-the-parameter", ValidationProvider.llmApiKey(request));

		request.addHeader(ValidationProvider.HEADER_LLM_API_KEY, " ");
		assertEquals("from-the-parameter", ValidationProvider.llmApiKey(request), "a blank header is ignored");
	}

	@Test
	void noKey() {
		assertNull(ValidationProvider.llmApiKey(new MockHttpServletRequest()));
	}

	@Test
	void theRecordedParametersDontContainTheKey() {
		final var details = new ServletRequestDetails();
		// as RestfulServer fills them: a modifiable copy of the parameters of the servlet request
		final Map<String, String[]> parameters = new HashMap<>();
		parameters.put(ValidationProvider.PARAM_LLM_API_KEY, new String[]{"secret"});
		parameters.put("profile", new String[]{"http://hl7.org/fhir/StructureDefinition/Patient"});
		details.setParameters(parameters);

		ValidationProvider.redactLlmApiKey(details);

		assertArrayEquals(new String[]{ValidationProvider.REDACTED},
								details.getParameters().get(ValidationProvider.PARAM_LLM_API_KEY));
		assertArrayEquals(new String[]{"http://hl7.org/fhir/StructureDefinition/Patient"},
								details.getParameters().get("profile"));
	}

	@Test
	void withoutTheParameterNothingIsAdded() {
		final var details = new ServletRequestDetails();
		details.setParameters(new HashMap<>(Map.of("profile", new String[]{"p"})));
		ValidationProvider.redactLlmApiKey(details);
		assertFalse(details.getParameters().containsKey(ValidationProvider.PARAM_LLM_API_KEY));
	}
}
