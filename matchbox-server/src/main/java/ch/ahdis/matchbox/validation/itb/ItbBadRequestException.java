package ch.ahdis.matchbox.validation.itb;

/**
 * An invalid ITB request: a missing or empty required input, an input value that is not valid, an unknown operation.
 * <p>
 * It is answered with HTTP 200 and a report with the result {@code FAILURE} that has the message, and not with HTTP
 * 400 and {@code {"error": message}} as the contract of the HL7 validator's ITB services has it
 * (hapifhir/org.hl7.fhir.core#2615, {@code itb-rest-spec.md} §2.6): ITB only keeps the status code of an answer that
 * is not 2xx, so the author of a test case would not see what is wrong in the step. Only a request that is not JSON
 * gets HTTP 400, as there is no request to report on.
 */
class ItbBadRequestException extends RuntimeException {
	ItbBadRequestException(final String message) {
		super(message);
	}
}
