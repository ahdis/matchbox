package ch.ahdis.matchbox.mappinglanguage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

import ch.ahdis.matchbox.util.http.HttpRequestWrapper;
import ch.ahdis.matchbox.util.metrics.MatchboxMetrics;
/*
 * #%L
 * Matchbox Server
 * %%
 * Copyright (C) 2018 - 2019 ahdis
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
import ca.uhn.fhir.context.FhirVersionEnum;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.hl7.fhir.convertors.factory.VersionConvertorFactory_40_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_43_N;
import org.hl7.fhir.instance.model.api.IBase;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IDomainResource;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.services.fml.StructureMapTools;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.annotation.ConditionalUrlParam;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.annotation.ResourceParam;
import ca.uhn.fhir.rest.api.Constants;
import ca.uhn.fhir.rest.api.EncodingEnum;
import ca.uhn.fhir.rest.api.MethodOutcome;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.RestfulServerUtils;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.UnprocessableEntityException;
import ch.ahdis.matchbox.CliContext;
import ch.ahdis.matchbox.util.MatchboxEngineSupport;
import ch.ahdis.matchbox.providers.StructureMapResourceProvider;
import ch.ahdis.matchbox.engine.MatchboxEngine;
import ch.ahdis.matchbox.engine.cli.VersionUtil;
import ch.ahdis.matchbox.engine.exception.MatchboxUnsupportedFhirVersionException;
import org.hl7.fhir.r4.model.Narrative.NarrativeStatus;
import ch.ahdis.matchbox.engine.R6Model;
import org.hl7.fhir.model.core.Bundle;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.fml.StructureMap;
import org.springframework.beans.factory.annotation.Value;

import org.jspecify.annotations.Nullable;

/**
 * StructureMapTransformProvider
 */
public class StructureMapTransformProvider extends StructureMapResourceProvider {

	protected final MatchboxEngineSupport matchboxEngineSupport;
	private final FhirContext fhirContext;
	private final @Nullable MatchboxMetrics matchboxMetrics;

	public StructureMapTransformProvider(@Value("${hapi.fhir.fhir_version}") final FhirVersionEnum serverFhirVersion,
													 final MatchboxEngineSupport matchboxEngineSupport,
													 final Optional<MatchboxMetrics> matchboxMetrics) {
		this.matchboxEngineSupport = matchboxEngineSupport;
		this.fhirContext = FhirContext.forCached(serverFhirVersion);
		this.matchboxMetrics = matchboxMetrics.orElse(null);
	}

	@Override
	public MethodOutcome create(final HttpServletRequest theRequest,
										 @ResourceParam final IBaseResource theResource,
										 @ConditionalUrlParam final @Nullable String theConditional,
										 final RequestDetails theRequestDetails) {
		this.createNarrative(theResource);
		return super.create(theRequest, theResource, theConditional, theRequestDetails);
	}

	@Override
	public MethodOutcome update(final HttpServletRequest theRequest,
										 final IDomainResource theResource,
										 final IIdType theId,
										 final @Nullable String theConditional,
										 final RequestDetails theRequestDetails) {
		this.createNarrative(theResource);
		return super.update(theRequest, theResource, theId, theConditional, theRequestDetails);
	}

	protected static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(StructureMapTransformProvider.class);


	@Operation(name = "$transform", type = org.hl7.fhir.r5.model.StructureMap.class, manualResponse = true, manualRequest = true)
	public void manualInputAndOutput(final HttpServletRequest theServletRequest,
												final HttpServletResponse theServletResponse) throws IOException {
		if (this.matchboxMetrics != null) {
			this.matchboxMetrics.addTransformation();
		}
		// Parse the request body, it is either a Parameters resource, or any resource
		final String body = new String(theServletRequest.getInputStream().readAllBytes()).trim();
		@Nullable String resource = null;

		EncodingEnum encoding = EncodingEnum.forContentType(theServletRequest.getContentType());
		if (encoding == null) {
			encoding = EncodingEnum.detectEncoding(body);
		}

		/*
		 * Parse the operation inputs:
		 * - 'source' (URL query parameter, optional): the StructureMap.url to use
		 * - 'resource' (input Parameters, optional): the resource to transform
		 * - 'model' (input Parameters, optional): some StructureDefinitions used by the StructureMap
		 * - 'map' (input Parameters, optional): the StructureMap (as resource or textual representation) to use
		 * - body (optional): the resource to transform
		 *
		 * Either 'source' or 'map' MUST be provided; if 'source' is provided, then it must exist in the server.
		 * 
		 * We need to differentiate two cases:
		 *   - input other FHIR versions the one we are in or a logical model: source as query http query parameter
		 *   - input same FHIR version, no logical model -> everything provided as ParameterResource
		 */
		
		// Check the URL parameter 'source' first, if present, it takes precedence over the body.
		// In that case, the body is the resource to transform.
		@Nullable String source = null;
		final Map<String, String[]> requestParams = theServletRequest.getParameterMap();
		if (requestParams.containsKey("source") && requestParams.get("source").length > 0) {
			if (requestParams.get("source").length > 1) {
				throw new InvalidRequestException("Only one 'source' parameter is allowed");
			}
			source = requestParams.get("source")[0];
			resource = body;
		}

		final List<StructureDefinition> models = new ArrayList<>(2);
		@Nullable StructureMap map = null;

		if (source == null) {
			// If no source was provided as URL parameter, then the body must be a Parameters resource, containing all
			// needed parameters.
			final IBaseResource bodyResource = this.parseResource(body);
			if (!(bodyResource instanceof final Parameters inputParameters)) {
					throw new InvalidRequestException("Expecting a Parameters resource in the body if no source query parameter is provided");
			}
	
			if (!inputParameters.hasParameter("resource")) {
				throw new InvalidRequestException("When the body is a Parameters resource, the parameter 'resource' MUST be present");
			}
			resource = inputParameters.getParameter("resource").getValueStringType().getValueNotNull();
			encoding = EncodingEnum.detectEncoding(resource);

			if (inputParameters.hasParameter("model")) {
				final IBaseResource model = this.parseResource(inputParameters.getParameter("model").getValueStringType().getValueNotNull());
				if (model instanceof final StructureDefinition structureDefinition) {
					models.add(structureDefinition);
				} else if (model instanceof final Bundle bundle) {
					for (final var entry : bundle.getEntryList()) {
						if (entry.getResource() instanceof final StructureDefinition structureDefinition) {
							models.add(structureDefinition);
						}
					}
				} else {
					throw new InvalidRequestException(
						"The parameter 'model' must be a StructureDefinition or Bundle resource");
				}
			}

			if (inputParameters.hasParameter("source")) {
				if (inputParameters.getParameter("source").getValue() instanceof final StringType sourceString) {
					source = sourceString.getValueNotNull();
				} else {
					throw new InvalidRequestException("The parameter 'source' must be a string");
				}
			}

			if (inputParameters.hasParameter("map")) {
				try {
					map =
						(StructureMap) this.parseResource(inputParameters.getParameter("map").getValueStringType().getValueNotNull());
				} catch (final Exception e) {
					final var tempEngine = this.matchboxEngineSupport.getMatchboxEngine(null, cliContext, true, false);
					map = tempEngine.parseMapR6(inputParameters.getParameter("map").getValueStringType().getValueNotNull());
				}
				if (map == null) {
					throw new InvalidRequestException("The parameter 'map' must be a StructureMap resource");
				}
			}

			if (source == null && map == null) {
				throw new InvalidRequestException("Either 'source' or 'map' parameter must be provided");
			}
		}

		// Initialize the Matchbox engine that will perform the transformation
		final CliContext cliContext = new CliContext(this.cliContext);
		final MatchboxEngine matchboxEngine;
		if (source != null) {
			matchboxEngine = this.matchboxEngineSupport.getMatchboxEngine(source, cliContext, true, false);
		} else {
			matchboxEngine = this.matchboxEngineSupport.getMatchboxEngine(null, cliContext, true, false);
		}
		if (matchboxEngine == null) {
			throw new UnprocessableEntityException("The Matchbox engine could not be initialized");
		}

		if (source != null) {
			map = matchboxEngine.getContext().fetchResource(StructureMap.class, source, org.hl7.fhir.model.core.VersionResolutionRules.defaultRule());
			if (map == null) {
				throw new UnprocessableEntityException("Map not available with canonical url " + source);
			}
		} else {
			// Store the map, as it is provided as a parameter
			matchboxEngine.getContext().cacheResource(map);
		}

		// Store the models, as they're provided as parameters
		for (final var model : models) {
			matchboxEngine.getContext().cacheResource(model);
		}

		try {
			final var responseContentType = this.parseRequestedResponseType(theServletRequest);
			theServletResponse.setContentType(responseContentType);

			final var resultParameters = new Parameters();
			var debugParameter = theServletRequest.getParameter("debug");
			Parameters.@Nullable ParametersParameterComponent traceToParameter = null;
			if ("true".equalsIgnoreCase(debugParameter)) {
				traceToParameter = resultParameters.addParameter();
				traceToParameter.setName("trace");
			}

			final var transformed = matchboxEngine.transform(resource,
																			 encoding == EncodingEnum.JSON,
																			 map.getUrl(),
																			 responseContentType.contains("json"), 
																			 traceToParameter);

			// if the debug=true flag is on the input, instead wrap this output in a Parameters resource
			// and return it
			if ("true".equalsIgnoreCase(debugParameter)) {
				// var outcome = parameters.addParameter();
				// outcome.setName("outcome");
				resultParameters.addParameter("result", new StringType(transformed));

				// Add in the parameters used for processing
				var paramsUsed = resultParameters.addParameter();
				paramsUsed.setName("parameters");
				paramsUsed.addPart()
					.setName("evaluator")
					.setValue(new StringType("Matchbox v" + VersionUtil.getVersion()));
				paramsUsed.addPart()
					.setName("map")
					.setResource(map);

				// Return the parameters resource, and let our wrapper handle the serialization in the right FHIR version
				final var wrapper = new HttpRequestWrapper(theServletRequest,
																		 theServletResponse,
																		 this.fhirContext.getVersion().getVersion());
				wrapper.writeResponse(R6Model.toR5(resultParameters));
			}
			else {
				// Return the transformed resource directly. It's a string, no
				theServletResponse.getOutputStream().write(transformed.getBytes(StandardCharsets.UTF_8));
			}
		} finally {
			// Let's clean up the engine of the models and map we've cached, if any
			// This allows re-use of the engine for other transformations, decreasing the startup time
			for (final var model : models) {
				matchboxEngine.getContext().dropResource(model);
			}
			if (source == null) {
				matchboxEngine.getContext().dropResource(map);
			}
		}
	}

	@Operation(name = "$convert", type = org.hl7.fhir.r5.model.StructureMap.class, idempotent = true, returnParameters = {
		@OperationParam(name = "output", type = IBase.class, min = 1, max = 1)})
	public IBaseResource convert(@OperationParam(name = "input", min = 1, max = 1) final IBaseResource content,
										  @OperationParam(name = "ig", min = 0, max = 1) final @Nullable String ig,
										  @OperationParam(name = "from", min = 0, max = 1) final @Nullable String from,
										  @OperationParam(name = "to", min = 0, max = 1) final @Nullable String to,
										  final HttpServletRequest theRequest) {
		// HAPI has already converted the textual map to a StructureMap resource if the Content-Type was right
		// (text/fhir-mapping)
		return content;
	}

	private Resource parseResource(String content) {
		content = content.trim();
		final IBaseResource resource;
		if (content.startsWith("<")) {
			resource = this.fhirContext.newXmlParser().parseResource(content);
		} else {
			resource = this.fhirContext.newJsonParser().parseResource(content);
		}
		return switch (resource) {
			case final org.hl7.fhir.r4.model.Resource r4 -> VersionConvertorFactory_40_N.convertResource(r4);
			case final org.hl7.fhir.r4b.model.Resource r4b -> VersionConvertorFactory_43_N.convertResource(r4b);
			case final org.hl7.fhir.r5.model.Resource r5 -> R6Model.fromR5(r5);
			default -> throw new MatchboxUnsupportedFhirVersionException("StructureMapTransformProvider",
			                                                             resource.getStructureFhirVersionEnum());
		};
	}

	private void createNarrative(final IBaseResource theResource) {
		final StructureMap map = (StructureMap) this.getCanonical(theResource);
		if (!map.hasText()) {
			final String render = StructureMapTools.render(map);
			switch (theResource) {
				case final org.hl7.fhir.r4.model.StructureMap r4 -> {
					r4.getText().setStatus(NarrativeStatus.GENERATED);
					r4.getText().setDiv(new XhtmlNode(NodeType.Element, "div"));
					r4.getText().getDiv().addTag("pre").addText(render);
				}
				case final org.hl7.fhir.r4b.model.StructureMap r4b -> {
					r4b.getText().setStatus(org.hl7.fhir.r4b.model.Narrative.NarrativeStatus.GENERATED);
					r4b.getText().setDiv(new XhtmlNode(NodeType.Element, "div"));
					r4b.getText().getDiv().addTag("pre").addText(render);
				}
				case final org.hl7.fhir.r5.model.StructureMap r5 -> {
					r5.getText().setStatus(org.hl7.fhir.r5.model.Narrative.NarrativeStatus.GENERATED);
					r5.getText().setDiv(new XhtmlNode(NodeType.Element, "div"));
					r5.getText().getDiv().addTag("pre").addText(render);
				}
				case null -> throw new IllegalStateException("StructureMapTransformProvider: theResource is null");
				default -> throw new MatchboxUnsupportedFhirVersionException("StructureMapTransformProvider",
																								 theResource.getStructureFhirVersionEnum());
			}
		}
	}

	private String parseRequestedResponseType(final HttpServletRequest theServletRequest) {
		final Set<String> highestRankedAcceptValues =
			RestfulServerUtils.parseAcceptHeaderAndReturnHighestRankedOptions(theServletRequest);
		String responseContentType = ca.uhn.fhir.rest.api.Constants.CT_FHIR_XML_NEW;
		if (highestRankedAcceptValues.contains(ca.uhn.fhir.rest.api.Constants.CT_FHIR_JSON_NEW)) {
			responseContentType = ca.uhn.fhir.rest.api.Constants.CT_FHIR_JSON_NEW;
		}
		// patch for fhir-kit-client https://github.com/Vermonster/fhir-kit-client/pull/143
		if (highestRankedAcceptValues.contains(ca.uhn.fhir.rest.api.Constants.CT_FHIR_JSON)) {
			responseContentType = Constants.CT_FHIR_JSON_NEW;
		}
		return responseContentType;
	}
}
