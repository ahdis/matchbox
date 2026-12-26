package org.hl7.fhir.utilities;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * matchbox: a rewrite of the core class (same name, it replaces the core class on the classpath of matchbox-server,
 * since org.hl7.fhir.core 7.0.11 in org.hl7.fhir.utilities, before in org.hl7.fhir.services.utilities). The requests
 * and responses with syntax highlighting (Prism), and a summary of the requests at the top (the code system and code of
 * a $validate-code request).
 * <p>
 * Thread safe, see {@link BaseClientLogger}: a request is written with its response.
 */
public class HTMLClientLogger extends BaseClientLogger {
	private static final Logger log = LoggerFactory.getLogger(HTMLClientLogger.class);
	/** as before in matchbox (upstream: 1000000): Prism highlights every body in the browser */
	private static final int MAX_REQUEST_BODY = 100000;
	/** the largest body that is parsed for the summary of a $validate-code request (it is parsed on the request thread) */
	private static final int MAX_SUMMARY_BODY = 1000000;
	private static final String HEADER = """
<script src="https://cdnjs.cloudflare.com/ajax/libs/prism/1.30.0/prism.min.js" integrity="sha512-HiD3V4nv8fcjtouznjT9TqDNDm1EXngV331YGbfVGeKUoH+OLkRTCMzA34ecjlgSQZpdHZupdSrqHY+Hz3l6uQ==" crossorigin="anonymous" referrerpolicy="no-referrer"></script>
<script src="https://cdnjs.cloudflare.com/ajax/libs/prism/1.30.0/components/prism-json.min.js" integrity="sha512-QXFMVAusM85vUYDaNgcYeU3rzSlc+bTV4JvkfJhjxSHlQEo+ig53BtnGkvFTiNJh8D+wv6uWAQ2vJaVmxe8d3w==" crossorigin="anonymous" referrerpolicy="no-referrer"></script>
<script src="https://cdnjs.cloudflare.com/ajax/libs/prism/1.30.0/components/prism-http.min.js" integrity="sha512-3KphgbiKTzK2CNxlSgUKypipTV7tWknO5czNb+E7H4CeHOOSer2s2rIOCTuz8NsY1zm+B9tP9Ul2JX/tmdyOYg==" crossorigin="anonymous" referrerpolicy="no-referrer"></script>
<link rel="stylesheet" href="https://cdnjs.cloudflare.com/ajax/libs/prism/1.30.0/themes/prism.min.css" integrity="sha512-tN7Ec6zAFaVSG3TpNAKtk4DOHNpSwKHxxrsiw4GHKESGPs5njn/0sMCUMl2svV4wo4BK/rCP7juYz+zx+l6oeQ==" crossorigin="anonymous" referrerpolicy="no-referrer" />
<script>
document.addEventListener('DOMContentLoaded', function () {
    document.querySelectorAll('code.language-json').forEach((block) => {
    	const json = block.textContent.trim();
    	console.log("JSON length", json.length);
    	if (!json.startsWith("{\\n") && json.length < 3000) {
			try {
				const parsed = JSON.parse(block.textContent);
				block.textContent = "\\n" + JSON.stringify(parsed, null, 3);
			} catch (e) {
				console.error('Failed to parse JSON:', e);
			}
		}
	});
	document.querySelectorAll('pre code').forEach((block) => {
		Prism.highlightElement(block);
	});
	
	document.body.prepend(document.createElement('hr'));
	const summaries = document.createElement('div');
	summaries.innerHTML = Array.from(document.querySelectorAll('span.summary'))
		.map(e => e.innerHTML)
		.join('<br>');
	document.body.prepend(summaries);
	const summaryTitle = document.createElement('h2');
	summaryTitle.innerText = "Summary of requests";
	document.body.prepend(summaryTitle);
});
</script>
<style>
pre { padding: 3px 1em !important; margin: 0 !important; }
pre code { font-size: 13px !important; line-height: 1.3 !important; }
.summary { display: none; }
</style>
""";

	private final FhirContext fhirContext = FhirContext.forR4Cached();
	/**
	 * whether the scripts and styles are written: with the first outcome that is written (the text of a request is
	 * only written with its outcome, see BaseClientLogger)
	 */
	private final AtomicBoolean headerWritten = new AtomicBoolean();

	public HTMLClientLogger(String log) throws IOException {
		super(log);
	}

	@Override
	protected String formatRequest(String id, String method, String url, List<String> headers, byte[] body) {
		final StringBuilder b = new StringBuilder();
		b.append("<hr/>").append(EOLN);
		b.append(String.format("<a id=\"l%s\">#%s</a>%n", id, id));
		b.append("<pre><code class=\"language-http\">");
		b.append(Utilities.escapeXml(method + " " + url + " HTTP/1.1")).append(EOLN);
		if (headers != null) {
			for (String s : headers) {
				b.append(Utilities.escapeXmlText(ToolingClientLogger.presentHeader(s))).append(EOLN);
			}
		}
		b.append("</code></pre>").append(EOLN);

		if (body != null) {
			final byte[] shown = body.length > MAX_REQUEST_BODY ? Arrays.copyOf(body, MAX_REQUEST_BODY) : body;
			b.append("<pre><code class=\"language-json\">");
			b.append(Utilities.escapeXmlText(new String(shown, StandardCharsets.UTF_8))).append(EOLN);
			b.append("</code></pre>").append(EOLN);

			try {
				if (body.length > MAX_SUMMARY_BODY) {
					// no summary
				} else if (url.contains("/ValueSet/$validate-code")) {
					this.debugVSValidateCode(b, body, id);
				} else if (url.contains("/CodeSystem/$validate-code")) {
					this.debugCSValidateCode(b, body, id);
				}
			} catch (final Exception e) {
				log.warn("Unable to summarize the request {}: {}", id, e.getMessage());
			}
		} else if (url.endsWith("/metadata")) {
			b.append(summary(id, "<strong>CapabilityStatement</strong>"));
		} else if (url.endsWith("/metadata?mode=terminology")) {
			b.append(summary(id, "<strong>TerminologyCapabilities</strong>"));
		} else if (url.contains("/CodeSystem?")) {
			b.append(summary(id, "<strong>CodeSystem search</strong>"));
		}
		return b.toString();
	}

	@Override
	protected String formatResponse(String outcome, List<String> headers, byte[] body, long elapsed) {
		final StringBuilder b = new StringBuilder(this.headerOnce());
		b.append("<br><pre><code class=\"language-http\">");
		b.append(Utilities.escapeXml(outcome)).append(EOLN);
		if (headers != null) {
			for (String s : headers) {
				b.append(Utilities.escapeXml(ToolingClientLogger.presentHeader(s))).append(EOLN);
			}
		}
		b.append("</code></pre>").append(EOLN);
		if (body != null) {
			b.append("<pre><code class=\"language-json\">");
			b.append(Utilities.escapeXml(new String(body, StandardCharsets.UTF_8))).append(EOLN);
			b.append("</code></pre>").append(EOLN);
		}
		return b.toString();
	}

	@Override
	protected String formatFailure(String error, long elapsed) {
		return this.headerOnce() + "<br><pre><code class=\"language-http\">No Response (" + Utilities.escapeXml(Utilities.describeDuration(elapsed))
			+ "): " + Utilities.escapeXml(error) + EOLN + "</code></pre>" + EOLN;
	}

	@Override
	protected String formatNoOutcome() {
		return this.headerOnce() + "<br><pre><code class=\"language-http\">No outcome was recorded for this request" + EOLN + "</code></pre>" + EOLN;
	}

	/**
	 * The scripts and styles, the first time; afterwards "".
	 */
	private String headerOnce() {
		return this.headerWritten.compareAndSet(false, true) ? HEADER + EOLN : "";
	}

	private static String summary(final String id, final String text) {
		return String.format("<span class=\"summary\"><a href=\"#l%s\">#%s</a> %s</span>%n", id, id, text);
	}

	private void debugVSValidateCode(final StringBuilder b, final byte[] body, final String id) {
		final var params = this.fhirContext.newJsonParser().parseResource(Parameters.class,
																		  new ByteArrayInputStream(body));
		final var url = Optional.ofNullable(params.getParameterValue("url"))
			.map(Type::primitiveValue)
			.orElseGet(() -> Optional.ofNullable(params.getParameter("valueSet"))
						.map(Parameters.ParametersParameterComponent::getResource)
						.map(ValueSet.class::cast)
						.map(ValueSet::getUrl)
						.orElse("unknown"));

		final Coding coding = codingOf(params);
		if (coding != null) {
			b.append(summary(id, "<strong>ValueSet $validate-code</strong> " + esc(coding.getSystem() + "#" + coding.getCode() + " in " + url)));
		} else if (params.hasParameter("code")) {
			final var code = (CodeType) params.getParameterValue("code");
			b.append(summary(id, "<strong>ValueSet $validate-code</strong> " + esc(code.getCode() + " in " + url)));
		} else {
			log.warn("No code, coding or codeableConcept in $validate-code");
		}
	}

	private void debugCSValidateCode(final StringBuilder b, final byte[] body, final String id) {
		final var params = this.fhirContext.newJsonParser().parseResource(Parameters.class,
																		  new ByteArrayInputStream(body));
		final Coding coding = codingOf(params);
		if (coding != null) {
			b.append(summary(id, "<strong>CodeSystem $validate-code</strong> " + esc(coding.getSystem() + "#" + coding.getCode())));
		}
	}

	/**
	 * The coding of a $validate-code request: the coding, or the first coding of the codeableConcept; null if there is
	 * none.
	 */
	private static Coding codingOf(final Parameters params) {
		if (params.getParameterValue("coding") instanceof Coding c) {
			return c;
		}
		if (params.getParameterValue("codeableConcept") instanceof CodeableConcept cc) {
			return cc.getCodingFirstRep();
		}
		return null;
	}

	private static String esc(final String s) {
		return Utilities.escapeXml(s);
	}
}
