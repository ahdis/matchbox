package ch.ahdis.matchbox.engine.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.utilities.ByteProvider;
import org.hl7.fhir.r4.formats.JsonParser;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.StructureMap;
import org.hl7.fhir.services.fml.StructureMapTools;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import ch.ahdis.matchbox.engine.MatchboxEngine;

/**
 * Regression test for #731.
 * <p>
 * Since org.hl7.fhir.core 7 a transform runs at most 1,000,000 rules and 60 seconds (the defaults of
 * {@code StructureMapTools}). A linear map over a large bundle runs into the rule limit: the map below runs about
 * 1 + 20 rules per entry, so a bundle with 50,000 entries needs more than 1,000,000 rules. The limits are settings
 * of the engine now.
 *
 * @see <a href="https://github.com/ahdis/matchbox/issues/731">Make FML transform limits configurable</a>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Issue731Test {

	private static final String MAP_URL = "http://matchbox.health/test/StructureMap/issue731";

	/**
	 * A linear map without recursion: for every entry, 20 cheap type checks run, each of them is a rule.
	 */
	private static final String MAP = """
		map "http://matchbox.health/test/StructureMap/issue731" = "Issue731"

		uses "http://hl7.org/fhir/StructureDefinition/Bundle" alias Bundle as source
		uses "http://hl7.org/fhir/StructureDefinition/Bundle" alias Bundle as target

		group main(source src : Bundle, target tgt : Bundle) {
		  src -> tgt.type = 'collection' "type";
		  src.entry as e then {
		    e.resource as r where ($this.ofType(FHIR.Patient)) -> tgt.total = 1 "r01";
		    e.resource as r where ($this.ofType(FHIR.Encounter)) -> tgt.total = 2 "r02";
		    e.resource as r where ($this.ofType(FHIR.Condition)) -> tgt.total = 3 "r03";
		    e.resource as r where ($this.ofType(FHIR.Procedure)) -> tgt.total = 4 "r04";
		    e.resource as r where ($this.ofType(FHIR.Claim)) -> tgt.total = 5 "r05";
		    e.resource as r where ($this.ofType(FHIR.Consent)) -> tgt.total = 6 "r06";
		    e.resource as r where ($this.ofType(FHIR.AllergyIntolerance)) -> tgt.total = 7 "r07";
		    e.resource as r where ($this.ofType(FHIR.DiagnosticReport)) -> tgt.total = 8 "r08";
		    e.resource as r where ($this.ofType(FHIR.MedicationRequest)) -> tgt.total = 9 "r09";
		    e.resource as r where ($this.ofType(FHIR.MedicationAdministration)) -> tgt.total = 10 "r10";
		    e.resource as r where ($this.ofType(FHIR.Immunization)) -> tgt.total = 11 "r11";
		    e.resource as r where ($this.ofType(FHIR.CarePlan)) -> tgt.total = 12 "r12";
		    e.resource as r where ($this.ofType(FHIR.Goal)) -> tgt.total = 13 "r13";
		    e.resource as r where ($this.ofType(FHIR.Device)) -> tgt.total = 14 "r14";
		    e.resource as r where ($this.ofType(FHIR.Specimen)) -> tgt.total = 15 "r15";
		    e.resource as r where ($this.ofType(FHIR.ServiceRequest)) -> tgt.total = 16 "r16";
		    e.resource as r where ($this.ofType(FHIR.Organization)) -> tgt.total = 17 "r17";
		    e.resource as r where ($this.ofType(FHIR.Practitioner)) -> tgt.total = 18 "r18";
		    e.resource as r where ($this.ofType(FHIR.Location)) -> tgt.total = 19 "r19";
		    e.resource as r where ($this.ofType(FHIR.Coverage)) -> tgt.total = 20 "r20";
		  } "entries";
		}
		""";

	/**
	 * Needs about 1,000,001 rules, one more than the default limit.
	 */
	private static final String LARGE_BUNDLE = bundleWithObservations(50_000);

	/**
	 * Needs about 201 rules.
	 */
	private static final String SMALL_BUNDLE = bundleWithObservations(10);

	private static final String DEFAULT_RULE_LIMIT_MESSAGE =
		"The transform ran more than " + MatchboxEngine.DEFAULT_TRANSFORM_MAX_RULES + " rules";

	private final MatchboxEngine engine;

	Issue731Test() throws Exception {
		this.engine = new MatchboxEngine.MatchboxEngineBuilder().getEngineR4();
		final StructureMap map = this.engine.parseMap(MAP);
		this.engine.addCanonicalResource(map);
	}

	@Test
	void largeBundleRunsIntoTheDefaultRuleLimit() {
		assertEquals(MatchboxEngine.DEFAULT_TRANSFORM_MAX_RULES, this.engine.getTransformMaxRules());
		final FHIRException e = assertThrows(FHIRException.class,
			() -> this.engine.transform(LARGE_BUNDLE, true, MAP_URL, true));
		assertTrue(e.getMessage().contains(DEFAULT_RULE_LIMIT_MESSAGE), e.getMessage());
	}

	@Test
	void largeBundleTransformsWithAHigherRuleLimit() throws Exception {
		final MatchboxEngine engine = new MatchboxEngine(this.engine);
		engine.setTransformMaxRules(2_000_000);
		assertTransformed(engine.transform(LARGE_BUNDLE, true, MAP_URL, true));
	}

	@Test
	void ruleLimitIsApplied() throws Exception {
		final MatchboxEngine engine = new MatchboxEngine(this.engine);
		engine.setTransformMaxRules(100);
		final FHIRException e = assertThrows(FHIRException.class,
			() -> engine.transform(SMALL_BUNDLE, true, MAP_URL, true));
		assertTrue(e.getMessage().contains("The transform ran more than 100 rules"), e.getMessage());

		engine.setTransformMaxRules(0);
		assertTransformed(engine.transform(SMALL_BUNDLE, true, MAP_URL, true));
	}

	@Test
	void timeLimitIsApplied() throws Exception {
		final MatchboxEngine engine = new MatchboxEngine(this.engine);
		engine.setTransformMaxRules(0);
		engine.setTransformMaxExecutionMillis(1);
		final FHIRException e = assertThrows(FHIRException.class,
			() -> engine.transform(LARGE_BUNDLE, true, MAP_URL, true));
		// the time limit includes the FHIRPath of the map: either the transform or one of its expressions runs out of it
		assertTrue(e.getMessage().contains("didn't finish within 0.001 seconds"), e.getMessage());

		engine.setTransformMaxExecutionMillis(0);
		assertTransformed(engine.transform(LARGE_BUNDLE, true, MAP_URL, true));
	}

	/**
	 * The transform of the library API inherited from ValidationEngine, which {@code transform(byte[], …)} calls too.
	 */
	@Test
	void limitsApplyToTheInheritedTransform() throws Exception {
		final MatchboxEngine engine = new MatchboxEngine(this.engine);
		engine.setTransformMaxRules(100);
		final ByteProvider small = ByteProvider.forBytes(SMALL_BUNDLE.getBytes(StandardCharsets.UTF_8));
		final FHIRException e = assertThrows(FHIRException.class,
			() -> engine.transform(small, FhirFormat.JSON, MAP_URL));
		assertTrue(e.getMessage().contains("The transform ran more than 100 rules"), e.getMessage());

		engine.setTransformMaxRules(0);
		assertEquals("collection", engine.transform(small, FhirFormat.JSON, MAP_URL).getNamedChildValue("type"));
	}

	/**
	 * The transform of the CLI ({@code -transform}), which reads the source from a file.
	 */
	@Test
	void limitsApplyToTheTransformOfTheCli(@TempDir final Path dir) throws Exception {
		final Path source = dir.resolve("bundle.json");
		Files.writeString(source, LARGE_BUNDLE);
		final FHIRException e = assertThrows(FHIRException.class,
			() -> this.engine.transform(source.toString(), MAP_URL));
		assertTrue(e.getMessage().contains(DEFAULT_RULE_LIMIT_MESSAGE), e.getMessage());

		final MatchboxEngine engine = new MatchboxEngine(this.engine);
		engine.setTransformMaxRules(2_000_000);
		assertEquals("collection", engine.transform(source.toString(), MAP_URL).getNamedChildValue("type"));
	}

	/**
	 * The conversion between FHIR versions (overridden for the limits) still converts natively a resource with a url;
	 * its conversion with StructureMaps needs the package hl7.fhir.xver.r4 from the registry and isn't tested here.
	 */
	@Test
	void transformVersionConvertsNatively(@TempDir final Path dir) throws Exception {
		final Path source = dir.resolve("valueset.json");
		Files.writeString(source, """
			{"resourceType":"ValueSet","url":"http://matchbox.health/test/ValueSet/issue731","status":"active"}
			""");
		final String r5 = new String(this.engine.transformVersion(source.toString(), "5.0", FhirFormat.JSON, null),
			StandardCharsets.UTF_8);
		assertTrue(r5.contains("\"resourceType\" : \"ValueSet\"") || r5.contains("\"resourceType\":\"ValueSet\""), r5);
		assertTrue(r5.contains("http://matchbox.health/test/ValueSet/issue731"), r5);
	}

	/**
	 * The defaults of the engine are those of org.hl7.fhir.core: a core update that changes them fails here.
	 */
	@Test
	void defaultsAreThoseOfCore() {
		final StructureMapTools core = new StructureMapTools(this.engine.getContext());
		assertEquals(core.getMaxRules(), MatchboxEngine.DEFAULT_TRANSFORM_MAX_RULES);
		assertEquals(core.getMaxExecutionMillis(), MatchboxEngine.DEFAULT_TRANSFORM_MAX_EXECUTION_MILLIS);
	}

	@Test
	void copyKeepsTheLimits() throws Exception {
		final MatchboxEngine engine = new MatchboxEngine(this.engine);
		engine.setTransformMaxRules(123);
		engine.setTransformMaxExecutionMillis(456);
		final MatchboxEngine copy = new MatchboxEngine(engine);
		assertEquals(123, copy.getTransformMaxRules());
		assertEquals(456, copy.getTransformMaxExecutionMillis());
	}

	private static void assertTransformed(final String json) throws Exception {
		final Bundle bundle = (Bundle) new JsonParser().parse(json);
		assertEquals(Bundle.BundleType.COLLECTION, bundle.getType());
	}

	/**
	 * A collection Bundle with the given number of minimal Observations, as JSON.
	 */
	private static String bundleWithObservations(final int count) {
		final StringBuilder sb = new StringBuilder(count * 200);
		sb.append("{\"resourceType\":\"Bundle\",\"type\":\"collection\",\"entry\":[");
		for (int i = 0; i < count; i++) {
			if (i > 0) {
				sb.append(',');
			}
			sb.append(String.format(
				"{\"fullUrl\":\"urn:uuid:00000000-0000-0000-0000-%012d\",\"resource\":{\"resourceType\":\"Observation\","
					+ "\"id\":\"obs-%d\",\"status\":\"final\",\"code\":{\"text\":\"synthetic\"}}}", i, i));
		}
		sb.append("]}");
		return sb.toString();
	}
}
