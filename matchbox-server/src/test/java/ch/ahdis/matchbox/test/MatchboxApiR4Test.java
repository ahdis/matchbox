package ch.ahdis.matchbox.test;

import ca.uhn.fhir.context.BaseRuntimeChildDefinition;
import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.RuntimeResourceDefinition;
import ca.uhn.fhir.jpa.dao.data.MbInstalledStructureDefinitionRepository;
import ca.uhn.fhir.jpa.packages.IHapiPackageCacheManager;
import ca.uhn.fhir.jpa.starter.Application;
import ca.uhn.fhir.rest.server.McpMatchboxBridge;
import ch.ahdis.matchbox.engine.MatchboxEngine;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import ch.ahdis.matchbox.examples.ValidateWithHttpClient;
import ch.ahdis.matchbox.util.MatchboxEngineSupport;
import ch.ahdis.matchbox.validation.ValidationProvider;
import ch.ahdis.matchbox.validation.gazelle.models.validation.Input;
import ch.ahdis.matchbox.validation.gazelle.models.validation.ValidationReport;
import ch.ahdis.matchbox.validation.gazelle.models.validation.ValidationRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Nullable;
import io.modelcontextprotocol.spec.McpSchema;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.apache.commons.io.FileUtils;
import org.hl7.fhir.instance.model.api.*;
import org.hl7.fhir.r4.model.*;
import org.hl7.fhir.r4.model.OperationOutcome.IssueSeverity;
import org.hl7.fhir.r4.model.OperationOutcome.OperationOutcomeIssueComponent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = WebEnvironment.DEFINED_PORT, properties = {"spring.ai.mcp.server.enabled=true",
	// no LLM key from the environment of the developer: llmApiKeyFromTheHeader expects none
	"matchbox.fhir.context.llm.apiKey="})
@ContextConfiguration(classes = {Application.class})
@ActiveProfiles({"tests", "test-r4"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MatchboxApiR4Test {
	private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MatchboxApiR4Test.class);
	private static final String TARGET_SERVER = "http://localhost:8081/matchboxv3";
	private static final FhirContext FHIR_CONTEXT = FhirContext.forR4Cached();

	private final ValidationClient validationClient = new ValidationClient(FHIR_CONTEXT, TARGET_SERVER + "/fhir");
	private final HttpClient httpClient = HttpClient.newHttpClient();
	private final ObjectMapper objectMapper = new ObjectMapper();

	@Value("${hapi.fhir.implementationguides.matchbox_health_test_ig_r4.version}")
	private String matchboxTestIgVersion;

	@Autowired
	protected MbInstalledStructureDefinitionRepository installedStructureDefinitionRepository;

	@Autowired
	private MatchboxEngineSupport matchboxEngineSupport;

	@Autowired
	private IHapiPackageCacheManager packageCacheManager;

	@Autowired
	private McpMatchboxBridge mcpMatchboxBridge;

	@BeforeAll
	void waitUntilStartup() throws Exception {
		ServerStartup.awaitServerReady(TARGET_SERVER, this.matchboxEngineSupport);
		CompareUtil.logMemory();
	}

	@AfterAll
	void releaseContext() {
		// JUnit can keep the PER_CLASS test instance until the end of the run: don't let it retain the closed context
		this.installedStructureDefinitionRepository = null;
		this.matchboxEngineSupport = null;
		this.packageCacheManager = null;
		this.mcpMatchboxBridge = null;
	}

	/**
	 * The MCP tool 'list-fhir-profiles-to-validate-for' used to issue a SEARCH on OperationDefinition and always
	 * failed with HTTP 400 (https://github.com/ahdis/matchbox/issues/686).
	 */
	@Test
	void mcpListFhirProfilesToValidateFor() {
		McpSchema.CallToolResult result = this.mcpMatchboxBridge.getFhirProfilesToValidateFor(null, null);
		assertNotEquals(Boolean.TRUE, result.isError(), () -> textOf(result));
		assertTrue(textOf(result).contains("http://hl7.org/fhir/StructureDefinition/Patient"));

		McpSchema.CallToolResult filtered = this.mcpMatchboxBridge.getFhirProfilesToValidateFor("Patient", "hl7.fhir.r4.core");
		assertNotEquals(Boolean.TRUE, filtered.isError(), () -> textOf(filtered));
		String filteredText = textOf(filtered);
		assertTrue(filteredText.contains("http://hl7.org/fhir/StructureDefinition/Patient"));
		assertFalse(filteredText.contains("http://hl7.org/fhir/StructureDefinition/Practitioner\""));
	}

	/**
	 * The MCP tool 'list-fhir-igs' lists only the current version of each IG, unless 'includeVersions' is true
	 * (https://github.com/ahdis/matchbox/issues/684).
	 */
	@Test
	void mcpListFhirIgs() throws Exception {
		// the IGs that are already installed (the ones of the test profile and their dependencies, which other tests may
		// have installed in further versions): the test installs two versions of another one
		final int currentIgs = totalOf(textOf(this.mcpMatchboxBridge.getFhirImplementationGuides(false)));
		final int igVersions = totalOf(textOf(this.mcpMatchboxBridge.getFhirImplementationGuides(true)));
		final String packageId = "matchbox.health.test.issue684";
		this.packageCacheManager.addPackageToCache(packageId, "0.1.0",
																 new ByteArrayInputStream(createEmptyPackage(packageId, "0.1.0")), "test");
		this.packageCacheManager.addPackageToCache(packageId, "0.2.0",
																 new ByteArrayInputStream(createEmptyPackage(packageId, "0.2.0")), "test");
		try {
			for (final Boolean includeVersions : new Boolean[]{null, false}) {
				final String text = textOf(this.mcpMatchboxBridge.getFhirImplementationGuides(includeVersions));
				assertTrue(text.contains("hl7.fhir.r4.core-4.0.1"), text);
				assertTrue(text.contains("matchbox.health.test.ig.r4-" + this.matchboxTestIgVersion), text);
				assertTrue(text.contains(packageId + "-0.2.0"), text);
				assertFalse(text.contains(packageId + "-0.1.0"), text);
				assertEquals(currentIgs + 1, totalOf(text), text);
			}

			final String text = textOf(this.mcpMatchboxBridge.getFhirImplementationGuides(true));
			assertTrue(text.contains("hl7.fhir.r4.core-4.0.1"), text);
			assertTrue(text.contains("matchbox.health.test.ig.r4-" + this.matchboxTestIgVersion), text);
			assertTrue(text.contains(packageId + "-0.2.0"), text);
			assertTrue(text.contains(packageId + "-0.1.0"), text);
			assertEquals(igVersions + 2, totalOf(text), text);
		} finally {
			this.packageCacheManager.uninstallPackage(packageId, "0.2.0");
			this.packageCacheManager.uninstallPackage(packageId, "0.1.0");
		}
	}

	private static byte[] createEmptyPackage(final String packageId, final String version) throws IOException {
		final var out = new ByteArrayOutputStream();
		try (final var tar = new TarArchiveOutputStream(new GzipCompressorOutputStream(out))) {
			addTarEntry(tar, "package/package.json", """
				{
				  "name": "%s",
				  "version": "%s",
				  "fhirVersions": ["4.0.1"],
				  "dependencies": { "hl7.fhir.r4.core": "4.0.1" }
				}
				""".formatted(packageId, version));
		}
		return out.toByteArray();
	}

	/**
	 * The total of the search result (Bundle) that an MCP tool returned as JSON.
	 */
	private static int totalOf(final String bundleJson) {
		final var matcher = java.util.regex.Pattern.compile("\"total\"\\s*:\\s*(\\d+)").matcher(bundleJson);
		assertTrue(matcher.find(), bundleJson);
		return Integer.parseInt(matcher.group(1));
	}

	private static String textOf(McpSchema.CallToolResult result) {
		StringBuilder sb = new StringBuilder();
		for (McpSchema.Content content : result.content()) {
			if (content instanceof McpSchema.TextContent textContent) {
				sb.append(textContent.text());
			}
		}
		return sb.toString();
	}

	@Test
	void validatePatientRawR4() {

		String patient = """
			<Patient xmlns="http://hl7.org/fhir">
				<id value="example"/>
				<text>
					<status value="generated"/>
					<div xmlns="http://www.w3.org/1999/xhtml">42 </div>
				</text>
			</Patient>""";

		IBaseOperationOutcome operationOutcome = this.validationClient.validate(patient, profileCore("Patient"));
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));

		String sessionIdFirst = getSessionId(operationOutcome);

		operationOutcome = this.validationClient.validate(patient,
																		  "http://hl7.org/fhir/StructureDefinition/Bundle");
		assertEquals(1, getValidationFailures((OperationOutcome) operationOutcome));

		String sessionIdF2nd = getSessionId(operationOutcome);
		assertEquals(sessionIdFirst, sessionIdF2nd);
	}

	/**
	 * The example of the how-to "Validate resources" (plain HttpClient and HAPI to parse the result) works, and the
	 * server answers as the how-to says.
	 */
	@Test
	void validateWithHttpClientExample() throws Exception {
		final String fhirBase = TARGET_SERVER + "/fhir";

		// the Patient of the how-to: an error, and the first issue describes the validation
		OperationOutcome outcome = ValidateWithHttpClient.validate(this.httpClient, fhirBase,
			"""
			{"resourceType": "Patient", "name": {"family": "Test"}}""", profileCore("Patient"));
		assertEquals(1, getValidationFailures(outcome));
		assertEquals(IssueSeverity.INFORMATION, outcome.getIssueFirstRep().getSeverity());
		assertTrue(outcome.getIssueFirstRep().getDiagnostics().startsWith("Validation for profile"),
					  outcome.getIssueFirstRep().getDiagnostics());
		final String patientError = firstError(outcome);
		assertTrue(patientError.contains("must be a JSON Array"), patientError);

		// a profile of an implementation guide
		final String profile = "http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-required";
		outcome = ValidateWithHttpClient.validate(this.httpClient, fhirBase,
			"""
			{"resourceType": "Practitioner"}""", profile);
		assertEquals(1, getValidationFailures(outcome));
		final String practitionerError = firstError(outcome);
		assertTrue(practitionerError.contains("Practitioner.identifier"), practitionerError);

		outcome = ValidateWithHttpClient.validate(this.httpClient, fhirBase,
			"""
			{"resourceType": "Practitioner", "identifier": [{"system": "urn:oid:2.51.1.3", "value": "7610000050719"}]}""",
			profile);
		assertEquals(0, getValidationFailures(outcome));

		// a request that can't be validated also gets HTTP 200, with a single error issue that says why
		outcome = ValidateWithHttpClient.validate(this.httpClient, fhirBase,
			"""
			{"resourceType": "Patient"}""", "http://example.org/StructureDefinition/unknown");
		assertSingleError(outcome, "not supported by this validator instance");

		outcome = ValidateWithHttpClient.validate(this.httpClient, fhirBase, "", profileCore("Patient"));
		assertSingleError(outcome, "No content provided");
	}

	private static final String LLM_QUERY = "/fhir/$validate?profile=" + profileCore("Patient")
		+ "&analyzeErrorsWithLlm=true&llmProvider=unsupported-test-provider&llmModelName=test-model";
	private static final String LLM_PATIENT = """
		{"resourceType": "Patient", "gender": "mannlich"}""";

	/**
	 * The API key of the LLM for one request is read from the header Matchbox-LLM-API-Key (#746). An unsupported provider
	 * shows whether the key arrived, without calling an LLM: with a key the connector fails with "Unsupported LLM
	 * provider", without one the configuration is invalid (the test pins the configured key to empty).
	 */
	@Test
	void llmApiKeyFromTheHeader() throws Exception {
		String outcome = this.postValidate(LLM_QUERY, LLM_PATIENT, "header-key");
		assertTrue(outcome.contains("Unsupported LLM provider"), outcome);

		outcome = this.postValidate(LLM_QUERY, LLM_PATIENT, null);
		assertTrue(outcome.contains("the LLM configuration is invalid"), outcome);
	}

	/**
	 * A browser client may send the header Matchbox-LLM-API-Key: the CORS preflight allows it (#746).
	 */
	@Test
	void corsAllowsTheLlmApiKeyHeader() throws Exception {
		final HttpRequest preflight = HttpRequest.newBuilder(new URI(TARGET_SERVER + LLM_QUERY))
			.method("OPTIONS", HttpRequest.BodyPublishers.noBody())
			.header("Origin", "http://browser.example.org")
			.header("Access-Control-Request-Method", "POST")
			.header("Access-Control-Request-Headers", "content-type,matchbox-llm-api-key")
			.build();
		final HttpResponse<String> response = this.httpClient.send(preflight, HttpResponse.BodyHandlers.ofString());
		assertEquals(200, response.statusCode(), response.body());
		final String allowedHeaders = response.headers().firstValue("Access-Control-Allow-Headers").orElse("");
		assertTrue(allowedHeaders.toLowerCase().contains("matchbox-llm-api-key"), allowedHeaders);
	}

	/**
	 * The parameter llmApiKey still works, and the access log records it as REDACTED (#746).
	 */
	@Test
	void llmApiKeyRedactedInTheAccessLog() throws Exception {
		final var accessLogger = (Logger) LoggerFactory.getLogger("fhirtest.access");
		final Level previousLevel = accessLogger.getLevel();
		final var appender = new ListAppender<ILoggingEvent>();
		appender.start();
		accessLogger.addAppender(appender);
		accessLogger.setLevel(Level.INFO);
		try {
			final String outcome = this.postValidate(LLM_QUERY + "&llmApiKey=secret-in-the-url", LLM_PATIENT, null);
			assertTrue(outcome.contains("Unsupported LLM provider"), outcome);

			// the interceptor logs when the processing is completed, which can be just after the response
			final long deadline = System.currentTimeMillis() + 5000;
			List<String> lines = List.of();
			while (System.currentTimeMillis() < deadline) {
				lines = appender.list.stream().map(ILoggingEvent::getFormattedMessage)
					.filter(line -> line.contains("llmApiKey")).toList();
				if (!lines.isEmpty()) {
					break;
				}
				Thread.sleep(50);
			}
			assertEquals(1, lines.size(), appender.list.toString());
			assertTrue(lines.getFirst().contains("llmApiKey=REDACTED"), lines.getFirst());
			assertFalse(lines.getFirst().contains("secret-in-the-url"), lines.getFirst());
		} finally {
			accessLogger.setLevel(previousLevel);
			accessLogger.detachAppender(appender);
		}
	}

	private String postValidate(final String pathAndQuery, final String body, final @Nullable String llmApiKeyHeader)
		throws Exception {
		final var builder = HttpRequest.newBuilder(new URI(TARGET_SERVER + pathAndQuery))
			.header("Content-Type", "application/fhir+json")
			.header("Accept", "application/fhir+json")
			.POST(HttpRequest.BodyPublishers.ofString(body));
		if (llmApiKeyHeader != null) {
			builder.header(ValidationProvider.HEADER_LLM_API_KEY, llmApiKeyHeader);
		}
		final HttpResponse<String> response = this.httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
		assertEquals(200, response.statusCode(), response.body());
		return response.body();
	}

	private static void assertSingleError(final OperationOutcome outcome, final String diagnostics) {
		assertEquals(1, outcome.getIssue().size());
		assertEquals(IssueSeverity.ERROR, outcome.getIssueFirstRep().getSeverity());
		assertTrue(outcome.getIssueFirstRep().getDiagnostics().contains(diagnostics),
					  outcome.getIssueFirstRep().getDiagnostics());
	}

	private static String firstError(final OperationOutcome outcome) {
		return outcome.getIssue().stream()
			.filter(issue -> issue.getSeverity() == IssueSeverity.ERROR)
			.findFirst().orElseThrow().getDiagnostics();
	}

	@Test
	void testValidateOperationDefinitionProfiles() {
		final CapabilityStatement capabilityStatement =
			this.validationClient.capabilities().ofType(CapabilityStatement.class).execute();

		final String validateOperationDefinitionUrl = capabilityStatement.getRestFirstRep().getOperation().stream()
			.filter(operation -> "validate".equals(operation.getName()))
			.findFirst()
			.orElseThrow()
			.getDefinition();
		assertNotEquals(null, validateOperationDefinitionUrl);

		final OperationDefinition operationDefinition = this.validationClient.read()
			.resource(OperationDefinition.class)
			.withUrl(validateOperationDefinitionUrl)
			.execute();

		final List<CanonicalType> profiles = operationDefinition.getParameter().stream()
			.filter(parameter -> "profile".equals(parameter.getName()))
			.findFirst()
			.orElseThrow()
			.getTargetProfile();
		assertTrue(profiles.size() > 150);

		final List<String> profileUrls = profiles.stream().map(CanonicalType::getValue).toList();

		// A base FHIR core resource profile must be listed
		assertTrue(profileUrls.contains("http://hl7.org/fhir/StructureDefinition/Patient"));
		final CanonicalType patientProfile = profiles.stream()
			.filter(canonical -> "http://hl7.org/fhir/StructureDefinition/Patient".equals(canonical.getValue()))
			.findFirst()
			.orElseThrow();
		assertEquals("hl7.fhir.r4.core", patientProfile.getExtensionString("ig-id"));

		// A profile from the custom test IG must also be listed
		final String testIgProfile = "http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-required";
		assertTrue(profileUrls.contains(testIgProfile));
		final CanonicalType testIgCanonical = profiles.stream()
			.filter(canonical -> testIgProfile.equals(canonical.getValue()))
			.findFirst()
			.orElseThrow();
		assertEquals("matchbox.health.test.ig.r4", testIgCanonical.getExtensionString("ig-id"));

		// Extensions, primitive types and complex types are not validatable and must not be listed as profiles
		assertFalse(profileUrls.contains("http://hl7.org/fhir/StructureDefinition/patient-citizenship"));
		assertFalse(profileUrls.contains("http://hl7.org/fhir/StructureDefinition/string"));
		assertFalse(profileUrls.contains("http://hl7.org/fhir/StructureDefinition/Address"));
	}

	@Test
	void verifyCachingImplementationGuides() {
		String resource = """
			<Practitioner xmlns="http://hl7.org/fhir">
				<identifier>
					<system value="urn:oid:2.51.1.3"/>
					<value value="7610000050719"/>
				</identifier>
			</Practitioner>""";

		// tests against base core profile
		String profileCore = profileCore("Practitioner");
		IBaseOperationOutcome operationOutcome = validationClient.validate(resource, profileCore);
		String sessionIdCore = getSessionId(operationOutcome);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		assertEquals("hl7.fhir.r4.core#4.0.1", getIg(operationOutcome));
		assertEquals(TARGET_SERVER + "/tx", getTxServer(operationOutcome));

		// tests against matchbox r4 test ig
		String profileMatchbox = "http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-required";
		operationOutcome = validationClient.validate(resource, profileMatchbox);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(operationOutcome));
		String sessionIdMatchbox = getSessionId(operationOutcome);

		// verify that we have have different validation engine
		assertNotEquals(sessionIdCore, sessionIdMatchbox);

		// check that the cached validation engine of core gets used
		operationOutcome = validationClient.validate(resource, profileCore);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		String sessionId2Core = getSessionId(operationOutcome);
		assertEquals(sessionIdCore, sessionId2Core);

		// check that the cached validation engine of matchbox r4 test ig is used again
		operationOutcome = validationClient.validate(resource, profileMatchbox);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		String sessionId2Matchbox = getSessionId(operationOutcome);
		assertEquals(sessionIdMatchbox, sessionId2Matchbox);

		// verifyCachingImplementationGuides: ch.ahdis.matchbox.test.MatchboxApiR4Test
		// HTTP 500 : HAPI-0389: Failed to call access method: java.lang.OutOfMemoryError: Java heap space
		// add new parameters should create a new validation engine for matchbox r4 test ig
		// Parameters parameters = new Parameters();
		// parameters.addParameter("txServer", "n/a");
		// operationOutcome = validationClient.validate(resource, profileMatchbox, parameters);
		// assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		// String sessionId2MatchboxTxNa = getSessionId(operationOutcome);
		// assertNotEquals(sessionIdMatchbox, sessionId2MatchboxTxNa);
		// assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(operationOutcome));
		// assertEquals("n/a", getTxServer(operationOutcome));

		// // add new parameters should create a new validation engine for default validation
		// operationOutcome = validationClient.validate(resource, profileCore, parameters);
		// String sessionId3CoreTxNa = getSessionId(operationOutcome);
		// assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		// assertNotEquals(sessionIdCore, sessionId3CoreTxNa);
		// assertEquals("n/a", getTxServer(operationOutcome));
	}

	/**
	 * The creation of an engine doesn't block the requests for other engines, and the requests for the same engine
	 * wait for its creation (#616).
	 */
	@Test
	void engineCreationDoesNotBlockOtherEngines() throws Exception {
		final String profileMatchbox = "http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-required";
		// the engine of the test IG is created again
		this.matchboxEngineSupport.getSessionCache().evictEnginesWithPackage("matchbox.health.test.ig.r4", this.matchboxTestIgVersion);

		final ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			final Future<MatchboxEngine> first = executor.submit(
				() -> this.matchboxEngineSupport.getMatchboxEngine(profileMatchbox, null, true, false));
			final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
			while (this.matchboxEngineSupport.numberOfEnginesInCreation() == 0 && !first.isDone()
				&& System.nanoTime() < deadline) {
				Thread.sleep(1);
			}
			assertFalse(first.isDone(), "the engine of the test IG was created before the test could check it");
			final Future<MatchboxEngine> second = executor.submit(
				() -> this.matchboxEngineSupport.getMatchboxEngine(profileMatchbox, null, true, false));

			// the main engine, while the engine of the test IG is being created
			final MatchboxEngine core = this.matchboxEngineSupport.getMatchboxEngine(profileCore("Practitioner"), null,
																											  true, false);
			assertNotNull(core);
			assertFalse(first.isDone(), "the request for the main engine waited for the creation of another engine");

			final MatchboxEngine created = first.get(60, TimeUnit.SECONDS);
			assertNotNull(created);
			assertNotSame(core, created);
			assertSame(created, second.get(60, TimeUnit.SECONDS));
			assertEquals(0, this.matchboxEngineSupport.numberOfEnginesInCreation());
		} finally {
			executor.shutdownNow();
		}

		final IBaseOperationOutcome operationOutcome = this.validationClient.validate("""
			<Practitioner xmlns="http://hl7.org/fhir">
				<identifier>
					<system value="urn:oid:2.51.1.3"/>
					<value value="7610000050719"/>
				</identifier>
			</Practitioner>""", profileMatchbox);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(operationOutcome));
	}

	/**
	 * The IG of a profile is cached, also when no package has the profile, until a package is installed or
	 * uninstalled (#616).
	 */
	@Test
	void igOfProfileIsLookedUpAgainAfterPackageChanges() throws Exception {
		final String packageId = "matchbox.health.test.issue616";
		final String profile = "http://matchbox.health/test/issue616/StructureDefinition/practitioner-name-required";
		assertNull(this.matchboxEngineSupport.getMatchboxEngine(profile, null, true, false));
		// the profile list of the Gazelle API isn't cached, its ETag follows the installed packages (#591)
		final HttpResponse<String> profilesBefore = this.getGazelleProfiles();
		assertFalse(profilesBefore.body().contains(profile));

		this.packageCacheManager.addPackageToCache(packageId, "0.1.0", new ByteArrayInputStream(createIssue616Package()),
																 "test");
		try {
			final MatchboxEngine engine = this.matchboxEngineSupport.getMatchboxEngine(profile, null, true, false);
			assertNotNull(engine);
			assertTrue(engine.getContext().getLoadedPackages().contains(packageId + "#0.1.0"));
			final HttpResponse<String> profilesInstalled = this.getGazelleProfiles();
			assertTrue(profilesInstalled.body().contains(profile));
			assertNotEquals(getETag(profilesBefore), getETag(profilesInstalled));
		} finally {
			this.packageCacheManager.uninstallPackage(packageId, "0.1.0");
		}
		assertNull(this.matchboxEngineSupport.getMatchboxEngine(profile, null, true, false));
		this.matchboxEngineSupport.onImplementationGuideUninstalled(packageId, "0.1.0");
		final HttpResponse<String> profilesAfter = this.getGazelleProfiles();
		assertFalse(profilesAfter.body().contains(profile));
		assertEquals(getETag(profilesBefore), getETag(profilesAfter));
	}

	private HttpResponse<String> getGazelleProfiles() throws Exception {
		final HttpRequest request = HttpRequest.newBuilder(new URI(TARGET_SERVER + "/gazelle/validation/v2/profiles"))
			.GET().build();
		final HttpResponse<String> response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
		assertEquals(200, response.statusCode());
		return response;
	}

	private static String getETag(final HttpResponse<String> response) {
		return response.headers().firstValue("ETag").orElseThrow();
	}

	private static byte[] createIssue616Package() throws IOException {
		final var out = new ByteArrayOutputStream();
		try (final var tar = new TarArchiveOutputStream(new GzipCompressorOutputStream(out))) {
			addTarEntry(tar, "package/package.json", """
				{
				  "name": "matchbox.health.test.issue616",
				  "version": "0.1.0",
				  "fhirVersions": ["4.0.1"],
				  "dependencies": { "hl7.fhir.r4.core": "4.0.1" }
				}
				""");
			addTarEntry(tar, "package/StructureDefinition-practitioner-name-required.json", """
				{
				  "resourceType": "StructureDefinition",
				  "id": "practitioner-name-required",
				  "url": "http://matchbox.health/test/issue616/StructureDefinition/practitioner-name-required",
				  "version": "0.1.0",
				  "name": "PractitionerNameRequired",
				  "status": "active",
				  "fhirVersion": "4.0.1",
				  "kind": "resource",
				  "abstract": false,
				  "type": "Practitioner",
				  "baseDefinition": "http://hl7.org/fhir/StructureDefinition/Practitioner",
				  "derivation": "constraint",
				  "differential": {
				    "element": [
				      { "id": "Practitioner", "path": "Practitioner" },
				      { "id": "Practitioner.name", "path": "Practitioner.name", "min": 1 }
				    ]
				  }
				}
				""");
		}
		return out.toByteArray();
	}

	private static void addTarEntry(final TarArchiveOutputStream tar, final String name, final String content)
		throws IOException {
		final byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
		final TarArchiveEntry entry = new TarArchiveEntry(name);
		entry.setSize(bytes.length);
		tar.putArchiveEntry(entry);
		tar.write(bytes);
		tar.closeArchiveEntry();
	}

	@Test
	void verifyIgVersioning() {
		String resource = """
			<Practitioner xmlns="http://hl7.org/fhir">
				<identifier>
					<system value="urn:oid:2.51.1.3"/>
					<value value="7610000050719"/>
				</identifier>
			</Practitioner>""";

		String profileMatchbox = "http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-required";

		// validate just with the profile, profile has no business version
		IBaseOperationOutcome operationOutcome = validationClient.validate(resource, profileMatchbox);
		String sessionIdFirst = getSessionId(operationOutcome);

		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(operationOutcome));

		// validate with the profile and the ig
		Parameters parameters = new Parameters();
		parameters.addParameter("ig", "matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion);
		operationOutcome = validationClient.validate(resource, profileMatchbox, parameters);
		String sessionIdSecond = getSessionId(operationOutcome);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(operationOutcome));
		assertEquals(sessionIdFirst, sessionIdSecond);

		operationOutcome = validationClient.validate(resource, profileMatchbox + "|" + this.matchboxTestIgVersion);
		String sessionIdThird = getSessionId(operationOutcome);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(operationOutcome));
		assertEquals(sessionIdFirst, sessionIdThird);

		// validate with the profile and the ig version, has an internal business version 9.9.9
		profileMatchbox = "http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-version-different-then-ig";
		operationOutcome = validationClient.validate(resource, profileMatchbox);
		String sessionIdForth = getSessionId(operationOutcome);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(operationOutcome));
		assertEquals(sessionIdFirst, sessionIdForth);

		operationOutcome = validationClient.validate(resource, profileMatchbox + "|" + this.matchboxTestIgVersion);
		String sessionIdFifth = getSessionId(operationOutcome);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(operationOutcome));
		assertEquals(sessionIdFirst, sessionIdFifth);
	}

	/**
	 * The server of the tests is read-only: an implementation guide of the parameter 'ig' that is not installed is not
	 * installed, and the validation is not done without it. See {@code LoadIgOnDemandR4Test} for a server that is not
	 * read-only.
	 */
	@Test
	void validateWithIgNotInstalled() {
		final String resource = "{\"resourceType\": \"Patient\"}";
		final Parameters parameters = new Parameters();
		parameters.addParameter("ig", "matchbox.health.test.ig.r4#9.9.9");
		final var operationOutcome = (OperationOutcome) validationClient.validate(
			resource, "http://hl7.org/fhir/StructureDefinition/Patient", parameters);
		assertEquals(1, operationOutcome.getIssue().size());
		assertEquals(OperationOutcome.IssueSeverity.ERROR, operationOutcome.getIssueFirstRep().getSeverity());
		assertEquals("The package matchbox.health.test.ig.r4#9.9.9 is not installed and the server is read-only, add it "
							 + "to the configuration of matchbox", operationOutcome.getIssueFirstRep().getDiagnostics());
	}

	@Test
	void verifyIgVersioningGazelle() throws Exception {
		String resource = """
			<Practitioner xmlns="http://hl7.org/fhir">
				<identifier>
					<system value="urn:oid:2.51.1.3"/>
					<value value="7610000050719"/>
				</identifier>
			</Practitioner>""";

		String profileMatchbox = "http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-required";

		// validate just with the profile, profile has no business version
		ValidationReport report = this.validateWithGazelle(resource, profileMatchbox);
		String sessionIdFirst = getSessionId(report);

		assertEquals(0, getValidationFailures(report));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(report));

		report = this.validateWithGazelle(resource, profileMatchbox + "|" + this.matchboxTestIgVersion);
		String sessionIdThird = getSessionId(report);
		assertEquals(0, getValidationFailures(report));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(report));
		assertEquals(sessionIdFirst, sessionIdThird);

		// validate with the profile and the ig version, has an internal business version 9.9.9
		profileMatchbox = "http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-version-different-then-ig";
		report = this.validateWithGazelle(resource, profileMatchbox);
		String sessionIdForth = getSessionId(report);
		assertEquals(0, getValidationFailures(report));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(report));
		assertEquals(sessionIdFirst, sessionIdForth);

		report = this.validateWithGazelle(resource, profileMatchbox + "|" + this.matchboxTestIgVersion);
		String sessionIdFifth = getSessionId(report);
		assertEquals(0, getValidationFailures(report));
		assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(report));
		assertEquals(sessionIdFirst, sessionIdFifth);
	}


	@Test
		// https://gazelle.ihe.net/jira/browse/EHS-431
	void validateEhs431() throws IOException {
		// IBaseOperationOutcome operationOutcome =
		// validationClient.validate(getContent("ehs-431.json"),
		// "http://fhir.ch/ig/ch-emed/StructureDefinition/ch-emed-document-medicationcard");
		IBaseOperationOutcome operationOutcome = validationClient.validate(getContent("ehs-431.json"),
																								 profileCore("Bundle"));
		log.debug(FHIR_CONTEXT.newJsonParser().encodeResourceToString(operationOutcome));
		assertEquals(1, getValidationFailures((OperationOutcome) operationOutcome));
	}

	@Test
	void validateEhs431Gazelle() throws Exception {
		ValidationReport report = this.validateWithGazelle(getContent("ehs-431.json"),
																			profileCore("Bundle"));
		assertEquals(1, getValidationFailures(report));
	}

	@Test
		// https://gazelle.ihe.net/jira/browse/EHS-419
	void validateEhs419() throws IOException {
		IBaseOperationOutcome operationOutcome = validationClient.validate(getContent("ehs-419.json"),
																								 profileCore("Patient"));
		log.debug(FHIR_CONTEXT.newJsonParser().encodeResourceToString(operationOutcome));
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
	}

	@Test
	void validateIgnoreError() {

		String patient = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\r\n" + //
						"<RelatedPerson xmlns=\"http://hl7.org/fhir\">\r\n" + //
						"    <extension url=\"http://hl7.org/fhir/StructureDefinition/patient-citizenship\">\r\n" + //
						"        <extension url=\"code\">\r\n" + //
						"            <valueCodeableConcept>\r\n" + //
						"                <coding>\r\n" + //
						"                    <system value=\"urn:iso:std:iso:3166\"/>\r\n" + //
						"                    <code value=\"CH\"/>\r\n" + //
						"                    <display value=\"Switzerland\"/>\r\n" + //
						"                </coding>\r\n" + //
						"            </valueCodeableConcept>\r\n" + //
						"        </extension>\r\n" + //
						"    </extension>\r\n" + //
						"    <patient>\r\n" + //
						"        <display value=\"Ungeborenes Kind\"/>\r\n" + //
						"    </patient>\r\n" + //
						"</RelatedPerson>";

		IBaseOperationOutcome operationOutcome = this.validationClient.validate(patient,
																										profileCore("RelatedPerson"));
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
	}

	@Test
	void validateIgnoreErrorMatchboxTest() throws Exception {
		String practitioner = "<Practitioner xmlns=\"http://hl7.org/fhir\">\n" + //
						"    <extension url=\"http://hl7.org/fhir/StructureDefinition/unknown\">\n" + //
						"        <valueCodeableConcept>\n" + //
						"            <coding>\n" + //
						"                <system value=\"urn:iso:std:iso:3166\" />\n" + //
						"                <code value=\"CH\" />\n" + //
						"                <display value=\"Switzerland\" />\n" + //
						"            </coding>\n" + //
						"        </valueCodeableConcept>\n" + //
						"    </extension>\n" + //
						"    <identifier>\n" + //
						"        <system value=\"urn:oid:2.51.1.3\" />\n" + //
						"        <value value=\"7610000050719\" />\n" + //
						"    </identifier>\n" + //
						"</Practitioner>";

		IBaseOperationOutcome operationOutcome = this.validationClient.validate(practitioner,"http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-required");
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));

		ValidationReport report = this.validateWithGazelle(practitioner, "http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-required");
		assertEquals(0, getValidationFailures(report));
	}

	@Test
	void validateEhs419Gazelle() throws Exception {
		ValidationReport report = this.validateWithGazelle(getContent("ehs-419.json"),
																			"http://hl7.org/fhir/StructureDefinition/Patient");
		assertEquals(0, getValidationFailures(report));
	}

	@Test
	void validateXVersionSlicingExtensions() throws Exception {

		String encounter = "<Encounter xmlns=\"http://hl7.org/fhir\">\n" + //
						"  <id value=\"EncounterExtR5\"/>\n" + //
						"  <meta>\n" + //
						"    <profile\n" + //
						"             value=\"http://matchbox.health/ig/test/r4/StructureDefinition/encounter-ext-r5\"/>\n" + //
						"  </meta>\n" + //
						"  <text>\n" + //
						"    <status value=\"extensions\"/>\n" + //
						"    <div xmlns=\"http://www.w3.org/1999/xhtml\"><p class=\"res-header-id\"><b>Generated Narrative: Encounter EncounterExtR5</b></p><a name=\"EncounterExtR5\"> </a><a name=\"hcEncounterExtR5\"> </a><div style=\"display: inline-block; background-color: #d9e0e7; padding: 6px; margin: 4px; border: 1px solid #8da1b4; border-radius: 5px; line-height: 60%\"><p style=\"margin-bottom: 0px\"/><p style=\"margin-bottom: 0px\">Profile: <a href=\"StructureDefinition-encounter-ext-r5.html\">Encounter</a></p></div><p><b>Extension Definition for Encounter.plannedStartDate for Version 5.0</b>: 2023-04-11</p><p><b>Extension Definition for Encounter.plannedEndDate for Version 5.0</b>: 2023-05-05</p><p><b>status</b>: In Progress</p><p><b>class</b>: <a href=\"http://terminology.hl7.org/6.3.0/CodeSystem-v3-ActCode.html#v3-ActCode-HH\">ActCode: HH</a> (home health)</p></div>\n" + //
						"  </text>\n" + //
						"  <extension\n" + //
						"             url=\"http://hl7.org/fhir/5.0/StructureDefinition/extension-Encounter.plannedStartDate\">\n" + //
						"    <valueDateTime value=\"2023-04-11\"/>\n" + //
						"  </extension>\n" + //
						"  <extension\n" + //
						"             url=\"http://hl7.org/fhir/5.0/StructureDefinition/extension-Encounter.plannedEndDate\">\n" + //
						"    <valueDateTime value=\"2023-05-05\"/>\n" + //
						"  </extension>\n" + //
						"  <status value=\"in-progress\"/>\n" + //
						"  <class>\n" + //
						"    <system value=\"http://terminology.hl7.org/CodeSystem/v3-ActCode\"/>\n" + //
						"    <code value=\"HH\"/>\n" + //
						"  </class>\n" + //
						"</Encounter>";

		IBaseOperationOutcome operationOutcome = this.validationClient.validate(encounter,
																			"http://matchbox.health/ig/test/r4/StructureDefinition/encounter-ext-r5");
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
	}

	@Test
	@Disabled("For some reason, the validation engine does not fail on unknown extensions with the default configuration, needs further investigation")
	void validateUnknownExtensionIsRejectedByDefault() throws Exception {
		final var patient = getContent("patient-dicom.json");
		final var operationOutcome = this.validationClient.validate(patient, profileCore("Patient"));
		assertEquals(1, getValidationFailures((OperationOutcome) operationOutcome));
	}

	@Test
	void validateUnknownExtensionIsAcceptedWithAny() throws Exception {
		final var patient = getContent("patient-dicom.json");
		final var parameters = new Parameters();
		parameters.addParameter("extensions", "any");

		final var operationOutcome = this.validationClient.validate(patient, profileCore("Patient"), parameters);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
	}

	@Test
	void validateUnknownExtensionIsAcceptedWithValidDomain() throws Exception {
		final var patient = getContent("patient-with-extension.json");
		final var parameters = new Parameters();
		parameters.addParameter("extensions", "http://fhir.ch");

		final var operationOutcome = this.validationClient.validate(patient, profileCore("Patient"), parameters);
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
	}

	@Test
	void validateUnknownExtensionIsRejectedWithWrongDomain() throws Exception {
		final var patient = getContent("patient-with-extension.json");
		final var parameters = new Parameters();
		parameters.addParameter("extensions", "http://not-used-by-the-resource.com");

		final var operationOutcome = this.validationClient.validate(patient, profileCore("Patient"), parameters);
		assertNotEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
	}

	/**
	 * Demonstrates the ClassCastException bug in ValueSetProvider when $validate-code is called with an inline
	 * ValueSet on an R4 server. The inMemoryTerminologySupport is constructed with an R4 FhirContext, so its
	 * internal R4Strategy tries to cast the R5 ValueSet (used internally after applyOnR5 conversion) to an
	 * R4 Resource → ClassCastException → HTTP 500.
	 *
	 * Expected behaviour after fix: HTTP 200 with a Parameters response.
	 */
	@Test
	void validateCodeWithInlineValueSet() throws Exception {
		final String parametersJson = """
			{
			  "resourceType": "Parameters",
			  "parameter": [
			    {
			      "name": "coding",
			      "valueCoding": {
			        "system": "http://terminology.hl7.org/CodeSystem/v3-ActStatus",
			        "code": "active"
			      }
			    },
			    {
			      "name": "valueSet",
			      "resource": {
			        "resourceType": "ValueSet",
			        "url": "http://example.org/test-vs",
			        "status": "active",
			        "compose": {
			          "include": [
			            {
			              "system": "http://terminology.hl7.org/CodeSystem/v3-ActStatus",
			              "concept": [
			                { "code": "active" },
			                { "code": "suspended" }
			              ]
			            }
			          ]
			        }
			      }
			    }
			  ]
			}
			""";

		final HttpRequest request = HttpRequest.newBuilder(
				new URI(TARGET_SERVER + "/tx/ValueSet/$validate-code"))
			.POST(HttpRequest.BodyPublishers.ofString(parametersJson))
			.header("Content-Type", "application/fhir+json")
			.header("Accept", "application/fhir+json")
			.build();

		final var response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
		String body = response.body();
		log.debug("$validate-code response status: {}", response.statusCode());
		log.debug("$validate-code response body: {}", body);

		// Currently fails with HTTP 500 due to ClassCastException (R5 ValueSet cast to R4 Resource
		// inside VersionCanonicalizer$R4Strategy). After the fix this should return 200.
		assertEquals(200, response.statusCode());
	}

	/**
	 * The internal terminology server knows nothing about the codes it accepts: {@code CodeSystem/$lookup} answers like
	 * an unknown code, with HTTP 404 and an OperationOutcome ({@code not-found}), and not with the failure of the
	 * provider (HTTP 404 "HAPI-0436: Resource null is not known" and "Failure during REST processing" in the log).
	 * The validator of org.hl7.fhir.core 7 calls {@code $lookup} for the properties of LOINC and SNOMED CT codes
	 * ({@code BaseWorkerContext.lookupProperties}), see {@link #validateObservationWithLoincCodeLooksUpOnInternalTxServer()}
	 * (https://github.com/ahdis/matchbox/issues/710).
	 */
	@Test
	void lookupOnInternalTxServer() throws Exception {
		final String parametersJson = """
			{
			  "resourceType": "Parameters",
			  "parameter": [
			    { "name": "system", "valueUri": "http://loinc.org" },
			    { "name": "code", "valueCode": "718-7" },
			    { "name": "property", "valueCode": "SCALE_TYP" }
			  ]
			}
			""";

		final HttpRequest request = HttpRequest.newBuilder(
				new URI(TARGET_SERVER + "/tx/CodeSystem/$lookup"))
			.POST(HttpRequest.BodyPublishers.ofString(parametersJson))
			.header("Content-Type", "application/fhir+json")
			.header("Accept", "application/fhir+json")
			.build();

		final var response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
		log.debug("$lookup response status: {}, body: {}", response.statusCode(), response.body());

		assertFalse(response.body().contains("HAPI-0436"),
						"HTTP " + response.statusCode() + ": " + response.body());
		assertEquals(404, response.statusCode());
		final var outcome = FHIR_CONTEXT.newJsonParser().parseResource(OperationOutcome.class, response.body());
		assertEquals(OperationOutcome.IssueType.NOTFOUND, outcome.getIssueFirstRep().getCode());
		assertTrue(outcome.getIssueFirstRep().getDetails().getText().contains("718-7"), response.body());
	}

	/**
	 * Validating an Observation with a LOINC code and a value makes the validator ask the terminology server for the
	 * properties of the code ({@code LoincObservationRules.lookup}, new in org.hl7.fhir.core 7). With the internal
	 * terminology server the code is unknown (see {@link #lookupOnInternalTxServer()}): the validation passes, and the
	 * server log has no warning "Failure during REST processing: ... HAPI-0436: Resource null is not known".
	 */
	@Test
	void validateObservationWithLoincCodeLooksUpOnInternalTxServer() {
		final String observation = """
			{
			  "resourceType": "Observation",
			  "status": "final",
			  "code": {
			    "coding": [ { "system": "http://loinc.org", "code": "2339-0", "display": "Glucose [Mass/volume] in Blood" } ]
			  },
			  "valueQuantity": { "value": 95, "unit": "mg/dL", "system": "http://unitsofmeasure.org", "code": "mg/dL" }
			}
			""";

		final ch.qos.logback.classic.Logger restFailures = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory
			.getLogger(ca.uhn.fhir.rest.server.interceptor.ExceptionHandlingInterceptor.class);
		final var appender = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
		appender.start();
		restFailures.addAppender(appender);
		final IBaseOperationOutcome operationOutcome;
		try {
			operationOutcome = this.validationClient.validate(observation,
																			  "http://hl7.org/fhir/StructureDefinition/Observation");
		} finally {
			restFailures.detachAppender(appender);
		}
		assertEquals(TARGET_SERVER + "/tx", getTxServer(operationOutcome));
		assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));

		final List<String> failures = appender.list.stream()
			.map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
			.toList();
		assertTrue(failures.isEmpty(), "requests to the internal terminology server failed: " + failures);
	}

	private static final String PROFILE_DOCUMENT_BUNDLE_A =
		"http://matchbox.health/ig/test/r4/StructureDefinition/document-bundleA";
	private static final String PROFILE_DOCUMENT_BUNDLE_B =
		"http://matchbox.health/ig/test/r4/StructureDefinition/document-bundleB";
	private static final String PROFILE_DOCUMENT_BUNDLE_C =
		"http://matchbox.health/ig/test/r4/StructureDefinition/document-bundleC";

	@Test
	void testDocumentCodeExtraction() throws Exception {
		final var entities = this.installedStructureDefinitionRepository.findAllByCanonicals(List.of(PROFILE_DOCUMENT_BUNDLE_A, PROFILE_DOCUMENT_BUNDLE_B, PROFILE_DOCUMENT_BUNDLE_C));
		assertEquals(3, entities.size());
		var entity = entities.getFirst();
		assertEquals("http://snomed.info/sct#41000179103", entity.getDocCompTypeCode());
		assertEquals("urn:oid:2.16.756.5.30.1.127.3.10.10#urn:che:epr:ch-vacd:immunization-administration:2022", entity.getDocCompCatCode());
		entity = entities.get(1);
		assertEquals("http://snomed.info/sct#761938008", entity.getDocCompTypeCode());
		assertNull(entity.getDocCompCatCode());
		entity = entities.get(2);
		assertEquals("http://snomed.info/sct#761931002", entity.getDocCompTypeCode());
		assertNull(entity.getDocCompCatCode());
	}

	@Test
	void testBundleGetProfilesMatches() throws Exception {
		final var documentJson = getContent("ch-vacd-document-immunization-administration.json");
		final var document = FHIR_CONTEXT.newJsonParser().parseResource(Bundle.class, documentJson);
		final var response = this.validationClient.operation()
			.onType("Bundle")
			.named("$get-profiles")
			.withParameter(Parameters.class, "resource", document)
			.returnResourceType(Parameters.class)
			.execute();
		assertNotNull(response);
	}

	@Test
	void testBundleGetProfilesMatchesAnyTypeCoding() throws Exception {
		final var document = getVacdDocument();
		// The type coding fixed by the profile (SNOMED CT 41000179103) isn't the first one anymore
		final var composition = (Composition) document.getEntryFirstRep().getResource();
		composition.getType().getCoding().addFirst(new Coding("http://loinc.org", "11369-6", "History of Immunization"));
		assertTrue(getProfilesOfDocument(document).contains(PROFILE_DOCUMENT_BUNDLE_A));
	}

	@Test
	void testBundleGetProfilesMatchesAnyCategoryCoding() throws Exception {
		final var document = getVacdDocument();
		// The category coding fixed by the profile isn't the first one of its category, which isn't the first one
		final var composition = (Composition) document.getEntryFirstRep().getResource();
		composition.getCategoryFirstRep().getCoding().addFirst(new Coding("http://example.org/category", "other", null));
		composition.getCategory().addFirst(new CodeableConcept(new Coding("http://example.org/category", "another", null)));
		assertTrue(getProfilesOfDocument(document).contains(PROFILE_DOCUMENT_BUNDLE_A));
	}

	@Test
	void testBundleGetProfilesRequiresTheFixedCategory() throws Exception {
		// The profile fixes a category coding, a document without it doesn't match
		final var withoutCategory = getVacdDocument();
		((Composition) withoutCategory.getEntryFirstRep().getResource()).getCategory().clear();
		assertFalse(getProfilesOfDocument(withoutCategory).contains(PROFILE_DOCUMENT_BUNDLE_A));

		final var withOtherCategory = getVacdDocument();
		((Composition) withOtherCategory.getEntryFirstRep().getResource()).getCategoryFirstRep().getCoding()
			.getFirst().setCode("other");
		assertFalse(getProfilesOfDocument(withOtherCategory).contains(PROFILE_DOCUMENT_BUNDLE_A));
	}

	@Test
	void testBundleGetProfilesWithoutFixedCategoryMatchesNoCategory() throws Exception {
		// Profile B doesn't fix a category
		final var document = getVacdDocument(new Coding("http://snomed.info/sct", "761938008", null));
		assertTrue(getProfilesOfDocument(document).contains(PROFILE_DOCUMENT_BUNDLE_B));
	}

	@Test
	void testBundleGetProfilesWithoutFixedCategoryMatchesAnyCategory() throws Exception {
		// Profile B doesn't fix a category
		final var document = getVacdDocument(new Coding("http://snomed.info/sct", "761938008", null),
		                                     new Coding("http://example.org/category", "random", null));
		assertTrue(getProfilesOfDocument(document).contains(PROFILE_DOCUMENT_BUNDLE_B));
	}

	@Test
	void testBundleGetProfilesMatchesOptionalFixedCategory() throws Exception {
		// Profile C fixes a category coding, but the category is optional
		final var document = getVacdDocument(
			new Coding("http://snomed.info/sct", "761931002", null),
			new Coding("urn:oid:2.16.756.5.30.1.127.3.10.10", "urn:che:epr:ch-vacd:vaccination-record:2022", null));
		assertTrue(getProfilesOfDocument(document).contains(PROFILE_DOCUMENT_BUNDLE_C));
	}

	@Test
	void testBundleGetProfilesWithOptionalFixedCategoryMatchesNoCategory() throws Exception {
		// Profile C fixes a category coding, but the category is optional
		final var document = getVacdDocument(new Coding("http://snomed.info/sct", "761931002", null));
		assertTrue(getProfilesOfDocument(document).contains(PROFILE_DOCUMENT_BUNDLE_C));
	}

	private Bundle getVacdDocument() throws IOException {
		final var documentJson = getContent("ch-vacd-document-immunization-administration.json");
		return FHIR_CONTEXT.newJsonParser().parseResource(Bundle.class, documentJson);
	}

	/**
	 * Returns the ch-vacd document, with the type and the categories of its Composition replaced by the given codings.
	 */
	private Bundle getVacdDocument(final Coding type, final Coding... categories) throws IOException {
		final var document = getVacdDocument();
		final var composition = (Composition) document.getEntryFirstRep().getResource();
		composition.setType(new CodeableConcept(type));
		composition.getCategory().clear();
		for (final var category : categories) {
			composition.addCategory(new CodeableConcept(category));
		}
		return document;
	}

	/**
	 * Returns the canonicals of the profiles that {@code Bundle/$get-profiles} returns for the document.
	 */
	private List<String> getProfilesOfDocument(final Bundle document) {
		final var response = this.validationClient.operation()
			.onType("Bundle")
			.named("$get-profiles")
			.withParameter(Parameters.class, "resource", document)
			.returnResourceType(Parameters.class)
			.execute();
		return response.getParameter().stream()
			.filter(parameter -> "profile".equals(parameter.getName()))
			.map(parameter -> parameter.getValue().primitiveValue())
			.toList();
	}

	@Test
	void testBundleGetProfilesDoesntMatch() throws Exception {
		final var documentXml = getContent("Bundle-51Doc-Gelbfieber.xml");
		final var document = FHIR_CONTEXT.newXmlParser().parseResource(Bundle.class, documentXml);
		final var response = this.validationClient.operation()
			.onType("Bundle")
			.named("$get-profiles")
			.withParameter(Parameters.class, "resource", document)
			.returnResourceType(Parameters.class)
			.execute();
		assertNotNull(response);
	}

	// Type-level $validate, https://github.com/ahdis/matchbox/issues/629

	private static final String PROFILE_IDENTIFIER_REQUIRED =
		"http://matchbox.health/ig/test/r4/StructureDefinition/practitioner-identifier-required";

	private static final String DOCUMENT_REFERENCE = """
		{
		  "resourceType": "DocumentReference",
		  "status": "current",
		  "content": [ { "attachment": { "contentType": "application/fhir+json", "url": "Bundle/1013" } } ]
		}""";

	private static final String PRACTITIONER_WITHOUT_IDENTIFIER = """
		{
		  "resourceType": "Practitioner",
		  "meta": { "profile": [ "%s" ] },
		  "name": [ { "family": "Brachialis" } ]
		}""".formatted(PROFILE_IDENTIFIER_REQUIRED);

	private static String inParameters(final String resource) {
		return """
			{ "resourceType": "Parameters", "parameter": [ { "name": "resource", "resource": %s } ] }""".formatted(resource);
	}

	@Test
	void validateTypeLevelFallsBackToBaseDefinition() throws Exception {
		// DocumentReference has no resource provider in matchbox, the request was answered with HAPI-0302 (404)
		for (final String body : List.of(DOCUMENT_REFERENCE, inParameters(DOCUMENT_REFERENCE))) {
			final OperationOutcome outcome = this.validateTypeLevel("DocumentReference", "", body);
			assertEquals(0, getValidationFailures(outcome), body);
			assertEquals(profileCore("DocumentReference"), getProfile(outcome));
			assertEquals("hl7.fhir.r4.core#4.0.1", getIg(outcome));
		}

		// A resource type with a resource provider in matchbox, and an invalid resource
		final OperationOutcome outcome = this.validateTypeLevel("Bundle", "", "{ \"resourceType\": \"Bundle\" }");
		assertEquals(profileCore("Bundle"), getProfile(outcome));
		assertTrue(getValidationFailures(outcome) > 0);
		assertTrue(outcome.getIssue().stream().anyMatch(issue -> issue.getDiagnostics().contains("Bundle.type")));
	}

	@Test
	void validateTypeLevelUsesMetaProfile() throws Exception {
		for (final String body : List.of(PRACTITIONER_WITHOUT_IDENTIFIER, inParameters(PRACTITIONER_WITHOUT_IDENTIFIER))) {
			final OperationOutcome outcome = this.validateTypeLevel("Practitioner", "", body);
			assertEquals(PROFILE_IDENTIFIER_REQUIRED, getProfile(outcome));
			assertEquals("matchbox.health.test.ig.r4#" + this.matchboxTestIgVersion, getIg(outcome));
			assertEquals(1, getValidationFailures(outcome), body);
		}
	}

	@Test
	void validateTypeLevelExplicitProfileWins() throws Exception {
		// The query parameter wins over the profile parameter of the envelope and over meta.profile
		final String envelope = """
			{
			  "resourceType": "Parameters",
			  "parameter": [
			    { "name": "profile", "valueUri": "http://example.org/unknown-profile" },
			    { "name": "resource", "resource": %s }
			  ]
			}""".formatted(PRACTITIONER_WITHOUT_IDENTIFIER);
		OperationOutcome outcome = this.validateTypeLevel("Practitioner", "?profile=" + profileCore("Practitioner"), envelope);
		assertEquals(profileCore("Practitioner"), getProfile(outcome));
		assertEquals("hl7.fhir.r4.core#4.0.1", getIg(outcome));

		// The profile parameter of the envelope wins over meta.profile
		outcome = this.validateTypeLevel("Practitioner", "", envelope.replace("http://example.org/unknown-profile",
		                                                                      profileCore("Practitioner")));
		assertEquals(profileCore("Practitioner"), getProfile(outcome));

		// The other validation parameters are query parameters, as on the system level
		outcome = this.validateTypeLevel("Practitioner", "?txServer=n/a", PRACTITIONER_WITHOUT_IDENTIFIER);
		assertEquals(PROFILE_IDENTIFIER_REQUIRED, getProfile(outcome));
		assertEquals("n/a", getTxServer(outcome));
	}

	@Test
	void validateTypeLevelSeveralMetaProfiles() throws Exception {
		final String practitioner = PRACTITIONER_WITHOUT_IDENTIFIER.replace(
			"\"%s\"".formatted(PROFILE_IDENTIFIER_REQUIRED),
			"\"%s\", \"%s\"".formatted(profileCore("Practitioner"), PROFILE_IDENTIFIER_REQUIRED));
		final OperationOutcome outcome = this.validateTypeLevel("Practitioner", "", practitioner);
		assertEquals(profileCore("Practitioner"), getProfile(outcome));
		assertTrue(outcome.getIssue().stream().anyMatch(
			issue -> issue.getSeverity() == IssueSeverity.INFORMATION
				&& issue.getDiagnostics().contains("declares several profiles in meta.profile")
				&& issue.getDiagnostics().contains(PROFILE_IDENTIFIER_REQUIRED)));
	}

	@Test
	void validateTypeLevelXml() throws Exception {
		final String practitioner = """
			<Practitioner%s>
			  <meta><profile value="%s"/></meta>
			  <text>
			    <status value="generated"/>
			    <div xmlns="http://www.w3.org/1999/xhtml">42</div>
			  </text>
			  <name><family value="Brachialis"/></name>
			</Practitioner>""";
		final String raw = practitioner.formatted(" xmlns=\"http://hl7.org/fhir\"", PROFILE_IDENTIFIER_REQUIRED);
		final String enveloped = """
			<Parameters xmlns="http://hl7.org/fhir">
			  <parameter>
			    <name value="resource"/>
			    <resource>
			      %s
			    </resource>
			  </parameter>
			</Parameters>""".formatted(practitioner.formatted("", PROFILE_IDENTIFIER_REQUIRED));
		for (final String body : List.of(raw, enveloped)) {
			final OperationOutcome outcome = this.validateTypeLevel("Practitioner", "", body);
			assertEquals(PROFILE_IDENTIFIER_REQUIRED, getProfile(outcome));
			assertEquals(1, getValidationFailures(outcome), body);
		}
	}

	@Test
	void validateTypeLevelParametersIsNotAnEnvelope() throws Exception {
		final OperationOutcome outcome = this.validateTypeLevel("Parameters", "", inParameters(DOCUMENT_REFERENCE));
		assertEquals(profileCore("Parameters"), getProfile(outcome));
		assertEquals(0, getValidationFailures(outcome));
	}

	@Test
	void validateTypeLevelRejectsOtherTypes() throws Exception {
		for (final String body : List.of(DOCUMENT_REFERENCE, inParameters(DOCUMENT_REFERENCE))) {
			final OperationOutcome outcome = this.validateTypeLevel("Practitioner", "", body);
			assertEquals(1, outcome.getIssue().size());
			assertEquals(IssueSeverity.ERROR, outcome.getIssueFirstRep().getSeverity());
			assertTrue(outcome.getIssueFirstRep().getDiagnostics().contains("'Practitioner'"));
			assertTrue(outcome.getIssueFirstRep().getDiagnostics().contains("'DocumentReference'"));
		}

		final OperationOutcome outcome = this.validateTypeLevel(
			"Practitioner",
			"",
			"{ \"resourceType\": \"Parameters\", \"parameter\": [ { \"name\": \"mode\", \"valueCode\": \"create\" } ] }");
		assertEquals(IssueSeverity.ERROR, outcome.getIssueFirstRep().getSeverity());
		assertTrue(outcome.getIssueFirstRep().getDiagnostics().contains("no 'resource' parameter"));
	}

	@Test
	void validateTypeLevelMalformedContentIsReportedByTheValidator() throws Exception {
		final OperationOutcome outcome = this.validateTypeLevel("Practitioner", "", "{ \"resourceType\": \"Practitioner\", ");
		assertEquals(profileCore("Practitioner"), getProfile(outcome));
		assertTrue(getValidationFailures(outcome) > 0);
	}

	@Test
	void validateTypeLevelUnknownTypeAndInstanceLevel() throws Exception {
		assertEquals(404, this.postFhir("/fhir/NotAResourceType/$validate", DOCUMENT_REFERENCE).statusCode());
		// The instance level is not supported
		assertNotEquals(200, this.postFhir("/fhir/DocumentReference/1/$validate", DOCUMENT_REFERENCE).statusCode());
	}

	@Test
	void validateSystemLevelIsUnchanged() throws Exception {
		// The profile is required
		HttpResponse<String> response = this.postFhir("/fhir/$validate", PRACTITIONER_WITHOUT_IDENTIFIER);
		assertEquals(200, response.statusCode());
		OperationOutcome outcome = FHIR_CONTEXT.newJsonParser().parseResource(OperationOutcome.class, response.body());
		assertEquals(IssueSeverity.ERROR, outcome.getIssueFirstRep().getSeverity());
		assertEquals("The 'profile' parameter must be provided", outcome.getIssueFirstRep().getDiagnostics());

		// A Parameters is the resource to validate, not an envelope
		response = this.postFhir("/fhir/$validate?profile=" + profileCore("DocumentReference"),
		                         inParameters(DOCUMENT_REFERENCE));
		outcome = FHIR_CONTEXT.newJsonParser().parseResource(OperationOutcome.class, response.body());
		assertEquals(profileCore("DocumentReference"), getProfile(outcome));
		assertTrue(getValidationFailures(outcome) > 0);
	}

	@Test
	void validateOperationDefinitionIsOnTypeLevel() {
		final OperationDefinition operationDefinition = this.validationClient.read()
			.resource(OperationDefinition.class)
			.withId("-s-validate")
			.execute();
		assertTrue(operationDefinition.getSystem());
		assertTrue(operationDefinition.getType());
		assertFalse(operationDefinition.getInstance());
		assertEquals("Resource", operationDefinition.getResource().getFirst().getValue());
	}

	private OperationOutcome validateTypeLevel(final String type, final String query, final String body) throws Exception {
		final HttpResponse<String> response = this.postFhir("/fhir/%s/$validate%s".formatted(type, query), body);
		assertEquals(200, response.statusCode(), response.body());
		return FHIR_CONTEXT.newJsonParser().parseResource(OperationOutcome.class, response.body());
	}

	private HttpResponse<String> postFhir(final String path, final String body) throws Exception {
		final HttpRequest request = HttpRequest.newBuilder(new URI(TARGET_SERVER + path))
			.POST(HttpRequest.BodyPublishers.ofString(body))
			.header("Content-Type", body.startsWith("<") ? "application/fhir+xml" : "application/fhir+json")
			.header("Accept", "application/fhir+json")
			.build();
		return this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
	}

	private static String getProfile(final IBaseOperationOutcome outcome) {
		IBaseExtension<?, ?> ext = getMatchboxValidationExtension(outcome);
		List<IBaseExtension<?, ?>> extensions = (List<IBaseExtension<?, ?>>) ext.getExtension();
		for (IBaseExtension<?, ?> next : extensions) {
			if (next.getUrl().equals("profile")) {
				return ((IPrimitiveType<?>) next.getValue()).getValueAsString();
			}
		}
		return null;
	}

	private String getContent(String resourceName) throws IOException {
		Resource resource = new ClassPathResource(resourceName);
		File file = resource.getFile();
		return FileUtils.readFileToString(file, StandardCharsets.UTF_8);
	}

	private ValidationReport validateWithGazelle(final String resource, final String profileId) throws Exception {
		final var gazelleRequestItem = new Input();
		gazelleRequestItem.setItemId("first");
		gazelleRequestItem.setContent(resource.getBytes(StandardCharsets.UTF_8));
		gazelleRequestItem.setId("request");
		gazelleRequestItem.setLocation("localhost");

		final var gazelleRequest = new ValidationRequest();
		gazelleRequest.setValidationProfileId(profileId);
		gazelleRequest.addInput(gazelleRequestItem);

		final HttpRequest request = HttpRequest.newBuilder(new URI(TARGET_SERVER + "/gazelle/validation/v2/validate"))
			.POST(HttpRequest.BodyPublishers.ofString(this.objectMapper.writeValueAsString(gazelleRequest)))
			.header("Content-Type", "application/json")
			.build();
		final var response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
		return this.objectMapper.readValue(response.body(), ValidationReport.class);
	}

	private static IBaseExtension<?, ?> getMatchboxValidationExtension(IBaseOperationOutcome theOutcome) {
		if (theOutcome == null) {
			return null;
		}
		RuntimeResourceDefinition ooDef = FHIR_CONTEXT.getResourceDefinition(theOutcome);
		BaseRuntimeChildDefinition issueChild = ooDef.getChildByName("issue");
		List<IBase> issues = issueChild.getAccessor().getValues(theOutcome);
		if (issues.isEmpty()) {
			return null;
		}
		IBase issue = issues.get(0);
		if (issue instanceof IBaseHasExtensions) {
			List<? extends IBaseExtension<?, ?>> extensions = ((IBaseHasExtensions) issue).getExtension();
			for (IBaseExtension<?, ?> nextSource : extensions) {
				if (nextSource.getUrl().equals("http://matchbox.health/validation")) {
					return nextSource;
				}
			}
		}
		return null;
	}

	private static String getSessionId(IBaseOperationOutcome outcome) {
		IBaseExtension<?, ?> ext = getMatchboxValidationExtension(outcome);
		List<IBaseExtension<?, ?>> extensions = (List<IBaseExtension<?, ?>>) ext.getExtension();
		for (IBaseExtension<?, ?> next : extensions) {
			if (next.getUrl().equals("sessionId")) {
				IPrimitiveType<?> value = (IPrimitiveType<?>) next.getValue();
				return value.getValueAsString();
			}
		}
		return null;
	}

	private static String getIg(IBaseOperationOutcome outcome) {
		IBaseExtension<?, ?> ext = getMatchboxValidationExtension(outcome);
		List<IBaseExtension<?, ?>> extensions = (List<IBaseExtension<?, ?>>) ext.getExtension();
		for (IBaseExtension<?, ?> next : extensions) {
			if (next.getUrl().equals("ig")) {
				IPrimitiveType<?> value = (IPrimitiveType<?>) next.getValue();
				return value.getValueAsString();
			}
		}
		return null;
	}

	private static String getSessionId(final ValidationReport report) {
		for (final var metadata : report.getAdditionalMetadata()) {
			if ("sessionId".equals(metadata.getName())) {
				return metadata.getValue();
			}
		}
		return null;
	}

	private static String getIg(final ValidationReport report) {
		for (final var metadata : report.getAdditionalMetadata()) {
			if ("ig".equals(metadata.getName())) {
				return metadata.getValue();
			}
		}
		return null;
	}

	private static String getTxServer(IBaseOperationOutcome outcome) {
		IBaseExtension<?, ?> ext = getMatchboxValidationExtension(outcome);
		List<IBaseExtension<?, ?>> extensions = (List<IBaseExtension<?, ?>>) ext.getExtension();
		for (IBaseExtension<?, ?> next : extensions) {
			if (next.getUrl().equals("txServer")) {
				IPrimitiveType<?> value = (IPrimitiveType<?>) next.getValue();
				return value.getValueAsString();
			}
		}
		return null;
	}

	private static int getValidationFailures(OperationOutcome outcome) {
		int fails = 0;
		if (outcome != null && outcome.getIssue() != null) {
			for (OperationOutcomeIssueComponent issue : outcome.getIssue()) {
				if (IssueSeverity.FATAL == issue.getSeverity()) {
					++fails;
				}
				if (IssueSeverity.ERROR == issue.getSeverity()) {
					++fails;
				}
			}
		}
		return fails;
	}

	private static int getValidationFailures(final ValidationReport report) {
		return report.getCounters().getNumberOfFailedWithErrors() + report.getCounters().getNumberOfUnexpectedErrors();
	}

	private static String profileCore(final String resourceName) {
		return "http://hl7.org/fhir/StructureDefinition/" + resourceName;
	}
}
