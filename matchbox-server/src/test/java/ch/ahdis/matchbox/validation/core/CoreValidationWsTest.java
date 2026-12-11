package ch.ahdis.matchbox.validation.core;

import ch.ahdis.matchbox.validation.MatchboxValidationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the error answers of {@code POST /core/validate}.
 */
class CoreValidationWsTest {

	private static final String REQUEST = """
		{"filesToValidate": [{"fileName": "p.json", "fileContent": "{\\"resourceType\\": \\"Patient\\"}"}]}""";

	/**
	 * The message of an unexpected exception is not for the client: it gets an error id.
	 */
	@Test
	void internalErrorDoesNotExposeTheException() {
		final var validationService = mock(MatchboxValidationService.class);
		when(validationService.newContext(any())).thenThrow(
			new IllegalStateException("Cannot open /etc/matchbox/secret.properties"));

		final var response = new CoreValidationWs(validationService).validate(REQUEST);

		assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
		assertNotNull(response.getBody());
		assertTrue(response.getBody().startsWith("Internal error, see the log of the server (error id "),
					  response.getBody());
		assertFalse(response.getBody().contains("secret"), response.getBody());
	}

	/**
	 * While the engine is not initialized, the client gets HTTP 503 with the fixed message.
	 */
	@Test
	void engineNotInitializedIsServiceUnavailable() {
		final var validationService = mock(MatchboxValidationService.class);
		when(validationService.newContext(any())).thenThrow(
			new MatchboxValidationService.EngineNotInitializedException());

		final var response = new CoreValidationWs(validationService).validate(REQUEST);

		assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
		assertEquals(MatchboxValidationService.EngineNotInitializedException.MESSAGE, response.getBody());
	}

	/**
	 * An invalid request is answered with what is wrong in it.
	 */
	@Test
	void badRequestSaysWhatIsWrong() {
		final var response = new CoreValidationWs(mock(MatchboxValidationService.class)).validate("{}");

		assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
		assertEquals(CoreValidationRequest.NO_FILES_PROVIDED_MESSAGE, response.getBody());
	}
}
