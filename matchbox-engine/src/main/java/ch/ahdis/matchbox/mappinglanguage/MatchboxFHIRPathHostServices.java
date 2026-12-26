package ch.ahdis.matchbox.mappinglanguage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Identifier;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.IHostApplicationServices;
import org.hl7.fhir.services.fml.FHIRPathHostServices;
import org.hl7.fhir.services.fml.StructureMapTools;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.ValidatorSettings;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.instance.utils.ValidationContext;
import org.jspecify.annotations.Nullable;

import ch.ahdis.matchbox.engine.MatchboxEngine;

/**
 * The FHIRPath host services of the FML transforms of a {@link MatchboxEngine}, given to the
 * {@link MatchboxStructureMapUtilities} with {@code setHostServices()} (since org.hl7.fhir.core 7.0.11; before, these
 * were patches of the core {@code FHIRPathHostServices}):
 * <ul>
 * <li>{@code resolve()} finds a resource in the Bundle it is in, as the validator does (#359)</li>
 * <li>{@code conformsTo()} validates with a validator of the engine and the engine's settings (core has a
 * {@code ValidatingFHIRPathHostServices}, which validates with the default settings)</li>
 * </ul>
 */
public class MatchboxFHIRPathHostServices extends FHIRPathHostServices {

	private final MatchboxEngine engine;
	private @Nullable IHostApplicationServices validationHostServices;

	public MatchboxFHIRPathHostServices(final StructureMapTools structureMapTools, final MatchboxEngine engine) {
		super(structureMapTools);
		this.engine = engine;
	}

	/**
	 * The host services of the validator of the engine, which resolve a reference in the Bundle of the element.
	 */
	private IHostApplicationServices getValidationHostServices() throws IOException {
		IHostApplicationServices services = this.validationHostServices;
		if (services == null) {
			services = this.engine.getValidator(FhirFormat.JSON).getFHIRPathEngine().getHostServices();
			this.validationHostServices = services;
		}
		return services;
	}

	@Override
	public @Nullable Base resolveReference(final FHIRPathEngine fpe, final @Nullable Object appContext, final String url,
														final @Nullable Identifier identifier, final @Nullable Base refContext) throws FHIRException {
		// a frame of its own (a ValidationContext must have one): this isn't a validation, it only resolves in the Bundle
		final var frame = new ValidationFrame(new ValidatorSettings(), new ValidatorSession(), new ArrayList<>());
		final var valContext = new ValidationContext(frame, (Element) refContext);
		try {
			final Base base = this.getValidationHostServices().resolveReference(fpe, valContext, url, identifier, refContext);
			if (base != null) {
				return base;
			}
		} catch (final IOException e) {
			throw new FHIRException("Unable to resolve '" + url + "': the validator could not be created", e);
		}
		return super.resolveReference(fpe, appContext, url, identifier, refContext);
	}

	@Override
	public boolean conformsToProfile(final FHIRPathEngine fpe, final @Nullable Object appContext, final Base item,
												final String url) throws FHIRException {
		final List<ValidationMessage> messages = new ArrayList<>();
		final InstanceValidator validator;
		final ValidationFrame frame;
		try {
			validator = this.engine.getValidator(FhirFormat.JSON);
			frame = new ValidationFrame(this.engine.getValidatorSettings(), new ValidatorSession(), appContext, messages);
		} catch (final IOException e) {
			throw new FHIRException("Unable to evaluate conformsTo('" + url + "'): the validator could not be created", e);
		}
		if (item instanceof final Resource resource) {
			validator.validate(frame, resource, url);
		} else if (item instanceof final Element element) {
			validator.validate(frame, null, element, url);
		} else {
			throw new FHIRException("Unable to evaluate conformsTo('" + url + "'): the item is not an element or a resource");
		}
		return messages.stream().noneMatch(message -> message.getLevel().isError());
	}
}
