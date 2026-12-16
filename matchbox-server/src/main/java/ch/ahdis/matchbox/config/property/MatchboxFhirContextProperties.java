package ch.ahdis.matchbox.config.property;

import jakarta.annotation.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The properties in 'matchbox.fhir.context'.
 *
 * @author Quentin Ligier
 **/
@Component
@ConfigurationProperties(prefix = "matchbox.fhir.context")
public class MatchboxFhirContextProperties {

	private @Nullable Map<String, Set<String>> suppressWarnInfo, suppressError;

	private @Nullable List<String> igsPreloaded;

	private boolean onlyOneEngine = false;

	/**
	 * The number of resources of the context that each engine keeps converted to the element model for resolve() in
	 * FHIRPath expressions (e.g. ConceptMaps in invariants), least recently used are dropped first; 0 to keep none.
	 */
	private int fetchCacheSize = ch.ahdis.matchbox.engine.MatchboxEngine.DEFAULT_FETCH_CACHE_SIZE;

	/**
	 * The most rules an FML transform can run, 0 or less for no limit (#731).
	 */
	private long transformMaxRules = ch.ahdis.matchbox.engine.MatchboxEngine.DEFAULT_TRANSFORM_MAX_RULES;

	/**
	 * The longest an FML transform can take (ms), 0 or less for no limit (#731).
	 */
	private long transformMaxExecutionMillis = ch.ahdis.matchbox.engine.MatchboxEngine.DEFAULT_TRANSFORM_MAX_EXECUTION_MILLIS;

	private boolean httpReadOnly = false;

	private boolean ssrfProtectionEnabled = true;

	private MatchboxFhirContextLlmProperties llm = new MatchboxFhirContextLlmProperties();

	public @Nullable Map<String, Set<String>> getSuppressWarnInfo() {
		return this.suppressWarnInfo;
	}

	public void setSuppressWarnInfo(final @Nullable Map<String, Set<String>> suppressWarnInfo) {
		this.suppressWarnInfo = suppressWarnInfo;
	}

	public @Nullable Map<String, Set<String>> getSuppressError() {
		return this.suppressError;
	}

	public void setSuppressError(final @Nullable Map<String, Set<String>> suppressError) {
		this.suppressError = suppressError;
	}

	public @Nullable List<String> getIgsPreloaded() {
		return this.igsPreloaded;
	}

	public void setIgsPreloaded(final @Nullable List<String> igsPreloaded) {
		this.igsPreloaded = igsPreloaded;
	}

	public void setOnlyOneEngine(final boolean onlyOneEngine) {
		this.onlyOneEngine = onlyOneEngine;
	}

	public boolean isOnlyOneEngine() {
		return this.onlyOneEngine;
	}

	public int getFetchCacheSize() {
		return this.fetchCacheSize;
	}

	public void setFetchCacheSize(final int fetchCacheSize) {
		this.fetchCacheSize = fetchCacheSize;
	}

	public long getTransformMaxRules() {
		return this.transformMaxRules;
	}

	public void setTransformMaxRules(final long transformMaxRules) {
		this.transformMaxRules = transformMaxRules;
	}

	public long getTransformMaxExecutionMillis() {
		return this.transformMaxExecutionMillis;
	}

	public void setTransformMaxExecutionMillis(final long transformMaxExecutionMillis) {
		this.transformMaxExecutionMillis = transformMaxExecutionMillis;
	}

	public void setHttpReadOnly(final boolean httpReadOnly) {
		this.httpReadOnly = httpReadOnly;
	}

	public boolean isHttpReadOnly() {
		return this.httpReadOnly;
	}

	public boolean isSsrfProtectionEnabled() {
		return this.ssrfProtectionEnabled;
	}

	public void setSsrfProtectionEnabled(final boolean ssrfProtectionEnabled) {
		this.ssrfProtectionEnabled = ssrfProtectionEnabled;
	}

	public MatchboxFhirContextLlmProperties getLlm() {
		return this.llm;
	}

	public void setLlm(final MatchboxFhirContextLlmProperties llm) {
		this.llm = llm;
	}
}
