package ch.ahdis.matchbox.test;

import ca.uhn.fhir.context.BaseRuntimeChildDefinition;
import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.RuntimeResourceDefinition;
import ca.uhn.fhir.jpa.starter.Application;

import ch.ahdis.matchbox.itb.ItbClient;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import ch.ahdis.matchbox.util.MatchboxEngineSupport;
import org.apache.commons.io.FileUtils;
import org.hl7.fhir.instance.model.api.*;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.OperationOutcome.IssueSeverity;
import org.hl7.fhir.r4.model.OperationOutcome.OperationOutcomeIssueComponent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

@SpringBootTest(webEnvironment = WebEnvironment.DEFINED_PORT)
@ContextConfiguration(classes = { Application.class })
@ActiveProfiles({"tests", "test-r5onr4"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public class MatchboxApiR5onR4Test {

  static public int getValidationFailures(OperationOutcome outcome) {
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

  private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MatchboxApiR5onR4Test.class);

  private String targetServer = "http://localhost:8085/matchboxv3";

  private final FhirContext context = FhirContext.forR4Cached();
  private final HttpClient httpClient = HttpClient.newHttpClient();

  @Autowired
  private MatchboxEngineSupport matchboxEngineSupport;

  @BeforeAll
  void waitUntilStartup() throws Exception {
    ServerStartup.awaitServerReady(this.targetServer, this.matchboxEngineSupport);
		CompareUtil.logMemory();
  }

  @AfterAll
  void releaseContext() {
    // JUnit can keep the PER_CLASS test instance until the end of the run: don't let it retain the closed context
    this.matchboxEngineSupport = null;
  }

  private static IBaseExtension<?, ?> getMatchboxValidationExtension(FhirContext theCtx,
      IBaseOperationOutcome theOutcome) {
    if (theOutcome == null) {
      return null;
    }
    RuntimeResourceDefinition ooDef = theCtx.getResourceDefinition(theOutcome);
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

  public String getSessionId(FhirContext ctx, IBaseOperationOutcome outcome) {
    IBaseExtension<?, ?> ext = getMatchboxValidationExtension(ctx, outcome);
    List<IBaseExtension<?, ?>> extensions = (List<IBaseExtension<?, ?>>) ext.getExtension();
    for (IBaseExtension<?, ?> next : extensions) {
      if (next.getUrl().equals("sessionId")) {
        IPrimitiveType<?> value = (IPrimitiveType<?>) next.getValue();
        return value.getValueAsString();
      }
    }
    return null;
  }

  private String getValidationValue(FhirContext ctx, IBaseOperationOutcome outcome, String name) {
    IBaseExtension<?, ?> ext = getMatchboxValidationExtension(ctx, outcome);
    List<IBaseExtension<?, ?>> extensions = (List<IBaseExtension<?, ?>>) ext.getExtension();
    for (IBaseExtension<?, ?> next : extensions) {
      if (next.getUrl().equals(name)) {
        IPrimitiveType<?> value = (IPrimitiveType<?>) next.getValue();
        return value.getValueAsString();
      }
    }
    return null;
  }

  public String getIg(FhirContext ctx, IBaseOperationOutcome outcome) {
    return getValidationValue(ctx, outcome, "ig");
  }

  public String getFhirVersion(FhirContext ctx, IBaseOperationOutcome outcome) {
    return getValidationValue(ctx, outcome, "fhirVersion");
  }

  public String getTxServer(FhirContext ctx, IBaseOperationOutcome outcome) {
    return getValidationValue(ctx, outcome, "txServer");
  }

  @Test
  public void validatePatientRawR5() {
    ValidationClient validationClient = new ValidationClient(this.context, this.targetServer + "/fhir");

    String patient = "<Patient xmlns=\"http://hl7.org/fhir\">\n" + "            <id value=\"example\"/>\n"
        + "            <text>\n" + "               <status value=\"generated\"/>\n"
        + "               <div xmlns=\"http://www.w3.org/1999/xhtml\">42 </div>\n" + "            </text>\n"
        + "         </Patient>\n";

    IBaseOperationOutcome operationOutcome = validationClient.validate(patient,
        "http://hl7.org/fhir/StructureDefinition/Patient|5.0.0");
    assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));

    String sessionIdFirst = getSessionId(this.context, operationOutcome);

    operationOutcome = validationClient.validate(patient,
        "http://hl7.org/fhir/StructureDefinition/Bundle|5.0.0");
    assertEquals(1, getValidationFailures((OperationOutcome) operationOutcome));

    String sessionIdF2nd = getSessionId(this.context, operationOutcome);
    assertEquals(sessionIdFirst,sessionIdF2nd);
  }

  @Test
  public void verifyCachingImplementationGuides() {
    ValidationClient validationClient = new ValidationClient(this.context, this.targetServer + "/fhir");

    String resource = "<Practitioner xmlns=\"http://hl7.org/fhir\">\n" + //
            "  <identifier>\n" + //
            "    <system value=\"urn:oid:2.51.1.3\"/>\n" + //
            "    <value value=\"7610000050719\"/>\n" + //
            "  </identifier>\n" + //
            "</Practitioner>";

    // tests against base core profile
    String profileCore = "http://hl7.org/fhir/StructureDefinition/Practitioner|5.0.0";
    IBaseOperationOutcome operationOutcome = validationClient.validate(resource, profileCore);
    String sessionIdCore = getSessionId(this.context, operationOutcome);
    assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
    assertEquals("hl7.fhir.r5.core#5.0.0", getIg(this.context, operationOutcome));
    assertEquals(this.targetServer + "/tx", this.getTxServer(this.context, operationOutcome));

    // check that the cached validation engine of core gets used
    operationOutcome = validationClient.validate(resource, profileCore);
    assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome));
    String sessionId2Core = getSessionId(this.context, operationOutcome);
    assertEquals(sessionIdCore, sessionId2Core);
  }

  @Test
  void validateR5WithIgParameter() {
    ValidationClient validationClient = new ValidationClient(this.context, this.targetServer + "/fhir");

    String patient = """
      {
        "resourceType": "Patient",
        "id": "example",
        "active": true
      }
      """;
    String profile = "http://hl7.org/fhir/StructureDefinition/Patient|5.0.0";
    final var parameters = new Parameters();
    parameters.addParameter("ig", "hl7.fhir.r5.core#5.0.0");
    final int transientEngines = this.matchboxEngineSupport.getSessionCache().numberOfTransientEngines();

    // with the ig parameter, the engine is for the FHIR version of the IG, not of the server
    IBaseOperationOutcome withIg = validationClient.validate(patient, profile, parameters);
    assertEquals(0, getValidationFailures((OperationOutcome) withIg),
                 this.context.newJsonParser().encodeResourceToString(withIg));
    assertEquals("hl7.fhir.r5.core#5.0.0", getIg(this.context, withIg));
    assertEquals("5.0.0", getFhirVersion(this.context, withIg));

    // the same engine as without the ig parameter, where the profile selects the IG
    IBaseOperationOutcome withoutIg = validationClient.validate(patient, profile);
    assertEquals(0, getValidationFailures((OperationOutcome) withoutIg));
    assertEquals(getSessionId(this.context, withoutIg), getSessionId(this.context, withIg));

    // and it is the preloaded engine (igsPreloaded), also created for the FHIR version of the IG
    assertEquals(transientEngines, this.matchboxEngineSupport.getSessionCache().numberOfTransientEngines());
  }

  @Test
  void validateWithIgAndFhirVersionOfTheServer() {
    ValidationClient validationClient = new ValidationClient(this.context, this.targetServer + "/fhir");

    String patient = """
      {
        "resourceType": "Patient",
        "id": "example",
        "active": true
      }
      """;
    String profile = "http://hl7.org/fhir/StructureDefinition/Patient|5.0.0";
    // the web UI sends every parameter of OperationDefinition/-s-validate with its default, fhirVersion too
    final var parameters = new Parameters();
    parameters.addParameter("ig", "hl7.fhir.r5.core#5.0.0");
    parameters.addParameter("fhirVersion", "4.0.1");

    // the FHIR version of the server doesn't win over the FHIR version of the IG
    IBaseOperationOutcome operationOutcome = validationClient.validate(patient, profile, parameters);
    assertEquals("5.0.0", getFhirVersion(this.context, operationOutcome),
                 this.context.newJsonParser().encodeResourceToString(operationOutcome));
    assertEquals(getSessionId(this.context, validationClient.validate(patient, profile)),
                 getSessionId(this.context, operationOutcome));
  }

  @Test
  void validateR5WithIgParameterItb() throws Exception {
    final var client = new ItbClient(this.targetServer + "/itb/fhir/");
    String patient = """
      {
        "resourceType": "Patient",
        "id": "example",
        "active": true
      }
      """;

    // the ITB API has the same engine for the ig input as $validate for the ig parameter
    final var tar = client.validate(patient, Map.of("profiles",
                                                                "http://hl7.org/fhir/StructureDefinition/Patient|5.0.0",
                                                                "ig", "hl7.fhir.r5.core#5.0.0"));
    final String operationOutcome = tar.getContext().getItem().stream()
      .filter(item -> "operationOutcome".equals(item.getName())).findFirst().orElseThrow().getValue();
    assertEquals("5.0.0", getFhirVersion(this.context,
                                         (IBaseOperationOutcome) this.context.newJsonParser().parseResource(operationOutcome)),
                 operationOutcome);
  }

  @Test
  void validateR5WithIgsCoreApi() throws Exception {
    // the core API has its own rule: sv if it is given, otherwise the FHIR version of the first implementation guide
    final String patient = "{\"resourceType\": \"Patient\", \"id\": \"example\", \"active\": true}";
    final String files = "\"filesToValidate\": [{\"fileName\": \"patient.json\", \"fileType\": \"json\", "
      + "\"fileContent\": " + new Gson().toJson(patient) + "}]";
    final String context = "\"igs\": [\"hl7.fhir.uv.extensions.r5#5.4.1\"], "
      + "\"profiles\": [\"http://hl7.org/fhir/StructureDefinition/Patient\"]";

    final String withoutSv = this.coreSessionId("{\"cliContext\": {" + context + "}, " + files + "}");
    final String withSv = this.coreSessionId("{\"cliContext\": {\"sv\": \"4.0.1\", " + context + "}, " + files + "}");
    // sv=4.0.1, the FHIR version of the server, is not replaced by the one of the implementation guide
    assertNotEquals(withoutSv, withSv);
  }

  private String coreSessionId(final String body) throws Exception {
    final HttpRequest request = HttpRequest.newBuilder(new URI(this.targetServer + "/core/validate"))
      .header("Content-Type", "application/json")
      .POST(HttpRequest.BodyPublishers.ofString(body))
      .build();
    final var response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    assertEquals(200, response.statusCode(), response.body());
    return JsonParser.parseString(response.body()).getAsJsonObject().get("sessionId").getAsString();
  }

  @Test
  // https://gazelle.ihe.net/jira/browse/EHS-431
  public void validateEhs431() throws IOException {
    //
    ValidationClient validationClient = new ValidationClient(this.context, this.targetServer + "/fhir");

    validationClient.capabilities();

    // IBaseOperationOutcome operationOutcome =
    // validationClient.validate(getContent("ehs-431.json"),
    // "http://fhir.ch/ig/ch-emed/StructureDefinition/ch-emed-document-medicationcard");
    IBaseOperationOutcome operationOutcome = validationClient.validate(getContent("ehs-431.json"),
        "http://hl7.org/fhir/StructureDefinition/Bundle|5.0.0");
    log.debug(this.context.newJsonParser().encodeResourceToString(operationOutcome));
    assertEquals(1, getValidationFailures((OperationOutcome) operationOutcome));
  }

  @Test
  // https://gazelle.ihe.net/jira/browse/EHS-419
  public void validateEhs419() throws IOException {
    //
    ValidationClient validationClient = new ValidationClient(this.context, this.targetServer + "/fhir");

    validationClient.capabilities();

    IBaseOperationOutcome operationOutcome = validationClient.validate(getContent("ehs-419.json"),
        "http://hl7.org/fhir/StructureDefinition/Patient|5.0.0");
    log.debug(this.context.newJsonParser().encodeResourceToString(operationOutcome));

    String responseInJson = new org.hl7.fhir.r4.formats.JsonParser().composeString((OperationOutcome) operationOutcome);
    assertEquals(0, getValidationFailures((OperationOutcome) operationOutcome), responseInJson);
  }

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
          new URI(targetServer + "/tx/ValueSet/$validate-code"))
      .POST(HttpRequest.BodyPublishers.ofString(parametersJson))
      .header("Content-Type", "application/fhir+json")
      .header("Accept", "application/fhir+json")
      .build();

    final var response = this.httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    log.debug("$validate-code response status: {}", response.statusCode());
    log.debug("$validate-code response body: {}", response.body());

    assertEquals(200, response.statusCode());
  }

  private String getContent(String resourceName) throws IOException {
    Resource resource = new ClassPathResource(resourceName);
    File file = resource.getFile();
    return FileUtils.readFileToString(file, StandardCharsets.UTF_8);
  }

}
