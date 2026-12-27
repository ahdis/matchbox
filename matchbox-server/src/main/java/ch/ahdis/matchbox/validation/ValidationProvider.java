package ch.ahdis.matchbox.validation;

/*
 * #%L
 * Matchbox Server
 * %%
 * Copyright (C) 2018 - 2020 ahdis
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.EncodingEnum;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import ch.ahdis.matchbox.CliContext;
import ch.ahdis.matchbox.config.MatchboxFhirVersion;
import ch.ahdis.matchbox.config.property.MatchboxFhirProperties;
import ch.ahdis.matchbox.validation.matchspark.LlmConnector;
import ch.ahdis.matchbox.engine.exception.MatchboxEngineCreationException;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import org.apache.commons.codec.digest.DigestUtils;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.hl7.fhir.instance.model.api.IBase;
import org.hl7.fhir.instance.model.api.IBaseOperationOutcome;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r5.model.*;
import org.hl7.fhir.model.extensions.ExtensionDefinitions;
import org.springframework.beans.factory.annotation.Autowired;
import com.fasterxml.jackson.databind.ObjectMapper;
import ch.ahdis.matchbox.validation.matchspark.LlmErrorMessage;

import jakarta.servlet.http.HttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.util.List;


/**
 * The HAPI provider of the operation $validate
 */
public class ValidationProvider {
	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ValidationProvider.class);

	public static final String PARAM_ANALYZE_ERRORS_WITH_LLM = "analyzeErrorsWithLlm";
	public static final String PARAM_LLM_PROVIDER = "llmProvider";
	public static final String PARAM_LLM_MODEL_NAME = "llmModelName";
	public static final String PARAM_LLM_API_KEY = "llmApiKey";
	/**
	 * The HTTP header with the API key of the LLM for one request. Preferred to the parameter {@link #PARAM_LLM_API_KEY}:
	 * a header isn't recorded with the URL in access logs, traces and proxy logs (#746).
	 */
	public static final String HEADER_LLM_API_KEY = "Matchbox-LLM-API-Key";
	/** The value that replaces the API key of the LLM in the recorded request parameters. */
	static final String REDACTED = "REDACTED";
	public static final String OPERATION_VALIDATE = "$validate";

	@Autowired
	protected MatchboxFhirProperties matchboxProps;

	@Autowired
	private MatchboxValidationService validationService;

	@Autowired
	private MatchboxFhirVersion matchboxFhirVersion;

	/**
	 * The langchain4j {@link ChatModelListener} beans (e.g. Micrometer/Observation listeners registered in
	 * {@link ch.ahdis.matchbox.config.MatchboxMetricsConfig}) to attach to the AI chat model built by
	 * {@link LlmConnector}, so that gen_ai.* metrics are actually recorded.
	 */
	@Autowired(required = false)
	private List<ChatModelListener> chatModelListeners = List.of();

//	@Operation(name = "$canonical", manualRequest = true, idempotent = true, returnParameters = {
//			@OperationParam(name = "return", type = IBase.class, min = 1, max = 1) })
//	public IBaseResource canonical(HttpServletRequest theRequest) {
//    String contentString = getContentString(theRequest, null);
//    EncodingEnum encoding = EncodingEnum.forContentType(theRequest.getContentType());
//    if (encoding == null) {
//      encoding = EncodingEnum.detectEncoding(contentString);
//    }
//    IBaseResource resource = null;
//    try {
//      // we still parse to catch wrongli formatted
//      resource = encoding.newParser(myFhirCtx).parseResource(contentString);
//      Canonicalizer canonicalizer= new Canonicalizer(this.myFhirCtx);
//      return canonicalizer.canonicalize(resource);
//    } catch (DataFormatException e) {
//      return getValidationMessageDataFormatException(e);
//    }
//		return null;
//	}

	/**
	 * The operation $validate, on the system level ({@code [base]/$validate}) and on the type level
	 * ({@code [base]/{Type}/$validate}, for any resource type).
	 * <p>
	 * HAPI binds this method on the system level only, {@link ch.ahdis.matchbox.MatchboxRestfulServer} routes the
	 * type-level requests to it. The resource type of the request tells which one it is.
	 */
	@Operation(name = OPERATION_VALIDATE, manualRequest = true, idempotent = true, returnParameters = {
		@OperationParam(name = "return", type = IBase.class, min = 1, max = 1)})
	public IBaseResource validate(final HttpServletRequest theRequest, final RequestDetails theRequestDetails) {
		// the access log (fhirtest.access) logs the parameters of the RequestDetails: not the API key of the LLM, which
		// is read from the servlet request
		redactLlmApiKey(theRequestDetails);
		try {
			// validate
			final var response = this.getValidation(theRequest, theRequestDetails.getResourceName());

			// check if validation response is an OperationOutcome and store it
			if (response instanceof final OperationOutcome operationOutcome) {
				this.validationService.saveForStatistics(operationOutcome);
			}

			// returns response in correct FHIR version
			return this.matchboxFhirVersion.convertForResponse(response);
		} catch (final BaseServerResponseException hapiException) {
			// check if exception contains a OperationOutcome
			final IBaseOperationOutcome operationOutcome = hapiException.getOperationOutcome();

			// store OperationOutcome
			if (operationOutcome != null) {
				this.validationService.saveForStatistics(MatchboxFhirVersion.convertToR5(operationOutcome, OperationOutcome.class));
			}

			// rethrow the exception
			throw hapiException;
		}
	}

	/**
	 * The API key of the LLM given with the request: the header {@link #HEADER_LLM_API_KEY}, otherwise the parameter
	 * {@link #PARAM_LLM_API_KEY}, otherwise {@code null}.
	 */
	static @Nullable String llmApiKey(final HttpServletRequest theRequest) {
		final String header = theRequest.getHeader(HEADER_LLM_API_KEY);
		if (header != null && !header.isBlank()) {
			return header;
		}
		return theRequest.getParameter(PARAM_LLM_API_KEY);
	}

	/**
	 * Replaces the value of the parameter {@link #PARAM_LLM_API_KEY} in the request details, which the access log
	 * records, with {@link #REDACTED}.
	 */
	static void redactLlmApiKey(final RequestDetails theRequestDetails) {
		if (theRequestDetails.getParameters().containsKey(PARAM_LLM_API_KEY)) {
			theRequestDetails.addParameter(PARAM_LLM_API_KEY, new String[]{REDACTED});
		}
	}

	/**
	 * @param type the resource type of a type-level request, {@code null} on the system level.
	 */
	private OperationOutcome getValidation(final HttpServletRequest theRequest, final @Nullable String type) {
		log.debug("$validate");

		// we extract here all config
		final CliContext cliContext = this.validationService.newContext(theRequest::getParameterValues);

		final String requestedProfile = theRequest.getParameter("profile");
		if (requestedProfile == null && type == null) {
			return this.getOoForError("The 'profile' parameter must be provided");
		}

		boolean reload = false;
		if (theRequest.getParameter("reload") != null) {
			reload = theRequest.getParameter("reload").equals("true");
		}

		String contentString = "";
		try {
			contentString = new String(theRequest.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		} catch (final Exception e) {
			log.error(e.getMessage(), e);
		}

		if (contentString.isEmpty()) {
			return this.getOoForError("No content provided in HTTP body");
		} else {
			log.trace(contentString);
		}

		EncodingEnum encoding = EncodingEnum.forContentType(theRequest.getContentType());
		if (encoding == null) {
			encoding = EncodingEnum.detectEncoding(contentString);
		}

		// On the type level, the resource may be wrapped in a Parameters and the profile is optional
		final ProfileSelection selection;
		if (type != null) {
			final ValidationContent content;
			try {
				content = ValidationContent.resolve(contentString, encoding, type);
			} catch (final ValidationContent.ValidationContentException e) {
				return this.getOoForError(e.getMessage());
			}
			contentString = content.content();
			selection = ProfileSelection.select(requestedProfile, content.envelopeProfile(), content.metaProfiles(), type);
		} else {
			selection = ProfileSelection.select(requestedProfile, null, List.of(), null);
		}
		if (selection == null) {
			return this.getOoForError("The 'profile' parameter must be provided");
		}

		final PreparedValidation prepared;
		try {
			this.validationService.useFhirVersionOfIg(cliContext);
			prepared = this.validationService.prepare(selection, cliContext, reload);
		} catch (final MatchboxEngineCreationException e) {
			return this.getOoForError(e.getMessage());
		}

		final ValidationResult result = this.validationService.validate(prepared, contentString, encoding);
		if (!result.isValidated()) {
			return this.getOoForError(result.failure());
		}

		final String sha3Hex = new DigestUtils("SHA3-256").digestAsHex(contentString + prepared.profile());
		final OperationOutcome oo = this.validationService.toOperationOutcome(sha3Hex, result);

		// Check if we should analyze errors with LLM, either from the request parameter or from the configuration
		boolean analyzeErrorsWithLlm = this.matchboxProps.getValidation().isAnalyzeErrorsWithLlm();
		if (theRequest.getParameter(PARAM_ANALYZE_ERRORS_WITH_LLM) != null) {
			analyzeErrorsWithLlm = Boolean.parseBoolean(theRequest.getParameter(PARAM_ANALYZE_ERRORS_WITH_LLM));
		}

		if (analyzeErrorsWithLlm && hasError(oo)) {
			// Use the Matchbox LLM configuration, and update it with the request parameters if provided
			final var llmConnectorConfig = this.matchboxProps.getContext().getLlm().clone();
			if (theRequest.getParameter(PARAM_LLM_PROVIDER) != null) {
				llmConnectorConfig.setProvider(theRequest.getParameter(PARAM_LLM_PROVIDER));
			}
			if (theRequest.getParameter(PARAM_LLM_MODEL_NAME) != null) {
				llmConnectorConfig.setModelName(theRequest.getParameter(PARAM_LLM_MODEL_NAME));
			}
			final String llmApiKey = llmApiKey(theRequest);
			if (llmApiKey != null) {
				llmConnectorConfig.setApiKey(llmApiKey);
			}

			if (!llmConnectorConfig.isValid()) {
				log.debug("LLM configuration is not valid, skipping AI analysis");
				oo.addIssue()
					.setSeverity(OperationOutcome.IssueSeverity.WARNING)
					.setCode(OperationOutcome.IssueType.REQUIRED)
					.setDiagnostics("The error outcome analysis was requested but the LLM configuration is invalid");
			} else {
				try {
					final var openAIConnector = LlmConnector.getConnector(llmConnectorConfig, this.chatModelListeners);
					final String json = FhirContext.forR5Cached().newJsonParser().encodeResourceToString(oo);
					final String aiResult = openAIConnector.interpretWithMatchbox(contentString, json);
					this.addAIIssueToOperationOutcome(oo, aiResult);
				} catch (final Exception e) {
					log.error("Error during AI analysis", e);
					// add the error to the OperationOutcome, so the client still gets the validation result
					this.addExceptionToOperationOutcome(oo, e);
				}
			}
		}

		return oo;
	}

	private OperationOutcome getOoForError(final @Nonnull String message) {
		final var oo = new OperationOutcome();
		final var issue = oo.addIssue();
		issue.setSeverity(OperationOutcome.IssueSeverity.ERROR);
		issue.setCode(OperationOutcome.IssueType.EXCEPTION);
		issue.setDiagnostics(message);
		issue.addExtension().setUrl(ExtensionDefinitions.EXT_ISSUE_SOURCE).setValue(new StringType("ValidationProvider"));
		return oo;
	}

	public void addAIIssueToOperationOutcome(final OperationOutcome outcome, final String aiResponse) {
		final var details = new CodeableConcept();
		details.setText("AI Analyze of the Operation Outcome");

		outcome.addIssue()
			.setSeverity(OperationOutcome.IssueSeverity.INFORMATION)
			.setCode(OperationOutcome.IssueType.INFORMATIONAL)
			.setDiagnostics(aiResponse)
			.setDetails(details)
			.addExtension()
			.setUrl("http://hl7.org/fhir/StructureDefinition/rendering-style")
			.setValue(new StringType("markdown"));
	}

	public void addExceptionToOperationOutcome(final OperationOutcome outcome, final Exception e) {
		var message = e.getMessage();
		if (message != null && message.strip().startsWith("{")) {
			try {
				// This is a best effort to extract a "message" field from a JSON error response from an LLM provider
				final ObjectMapper om = new ObjectMapper();
				final LlmErrorMessage parsed = om.readValue(message, LlmErrorMessage.class);
				if (parsed != null) {
					if (parsed.getMessage() != null && !parsed.getMessage().isBlank()) {
						message = parsed.getMessage();
					} else if (parsed.getError() != null) {
						final LlmErrorMessage.ErrorObject err = parsed.getError();
						if (err.getMessage() != null && !err.getMessage().isBlank()) {
							message = err.getMessage();
						} else if (err.getErrors() != null && !err.getErrors().isEmpty()) {
							final LlmErrorMessage.FieldError fe = err.getErrors().getFirst();
							if (fe.getMessage() != null && !fe.getMessage().isBlank()) {
								message = fe.getMessage();
							}
						} else if (err.getInfo() != null && !err.getInfo().isEmpty()) {
							message = err.getInfo().toString();
						}
					}
				}
			} catch (final Exception ex) {
				// Not a big deal, we just couldn't parse the JSON error message, so we will use the original JSON string
				log.debug("Could not parse LLM JSON error message: {}", ex.getMessage());
			}
		}

		outcome.addIssue()
			.setSeverity(OperationOutcome.IssueSeverity.ERROR)
			.setCode(OperationOutcome.IssueType.EXCEPTION)
			.setDiagnostics(message);
	}

	private boolean hasError(final OperationOutcome operationOutcome) {
		if (operationOutcome == null || operationOutcome.getIssue() == null) {
			return false;
		}
		for (final OperationOutcome.OperationOutcomeIssueComponent issue : operationOutcome.getIssue()) {
			if (issue.getSeverity() == OperationOutcome.IssueSeverity.ERROR || issue.getSeverity() == OperationOutcome.IssueSeverity.FATAL) {
				return true;
			}
		}
		return false;
	}
}

