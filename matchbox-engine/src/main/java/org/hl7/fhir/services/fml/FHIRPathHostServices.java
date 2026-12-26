package org.hl7.fhir.services.fml;

import org.apache.commons.lang3.NotImplementedException;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.exceptions.PathEngineException;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Identifier;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.ValueSet;
import org.hl7.fhir.model.core.VersionResolutionRules;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.services.fhirpath.FHIRPathUtilityClasses;
import org.hl7.fhir.services.fhirpath.IHostApplicationServices;
import org.hl7.fhir.services.fhirpath.TypeDetails;
import org.hl7.fhir.utilities.fhirpath.FHIRPathConstantEvaluationMode;
import org.hl7.fhir.utilities.validation.ValidationMessage;

import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.validation.instance.utils.ValidationContext;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;


public class FHIRPathHostServices implements IHostApplicationServices {

  private final StructureMapTools structureMapTools;
  private IHostApplicationServices validationHostServices;

  public FHIRPathHostServices(StructureMapTools structureMapTools) {
    this.structureMapTools = structureMapTools;
  }

  /**
   * we need to access the validation host services, we do this indirectly through matchboxengine
   * matchbox patch FML resolve() in Bundle #359
   * @return
   * @throws IOException
   */
  private IHostApplicationServices getValidationHostServices() throws IOException {
    if (validationHostServices != null)
      return validationHostServices;
    FHIRPathEngine fpe = ((ch.ahdis.matchbox.mappinglanguage.MatchboxStructureMapUtilities) structureMapTools).getEngine()
            .getValidator(FhirFormat.JSON).getFHIRPathEngine();
    validationHostServices = fpe.getHostServices();
    return validationHostServices;
  }

  public List<Base> resolveConstant(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
    Variables vars = (Variables) appContext;
    Base res = vars.getLocal(VariableMode.INPUT, name);
    if (res == null)
      res = vars.getLocal(VariableMode.OUTPUT, name);
    List<Base> result = new ArrayList<Base>();
    if (res != null) {
      result.add(res);
    } else if (vars.getConstants() != null) {
      result.addAll(vars.getConstants().resolve(name));
    }
    return result;
  }

  @Override
  public TypeDetails resolveConstantType(FHIRPathEngine engine, Object appContext, String name, FHIRPathConstantEvaluationMode mode) throws PathEngineException {
    if (!(appContext instanceof VariablesForProfiling))
      throw new Error("Internal Logic Error (wrong type '" + appContext.getClass().getName() + "' in resolveConstantType)");
    VariablesForProfiling vars = (VariablesForProfiling) appContext;
    VariableForProfiling v = vars.get(null, name);
    if (v == null)
      throw new PathEngineException("Unknown variable '" + name + "' from variables " + vars.summary());
    return v.getProperty().getTypes();
  }

  @Override
  public boolean log(String argument, List<Base> focus) {
    return true;
  }

  @Override
  public FHIRPathUtilityClasses.FunctionDetails resolveFunction(FHIRPathEngine engine, String functionName) {
    return structureMapTools.getServices() == null ? null : structureMapTools.getServices().resolveFunction(engine, functionName);
  }

  @Override
  public TypeDetails checkFunction(FHIRPathEngine engine, Object appContext, String functionName, TypeDetails focus, List<TypeDetails> parameters) throws PathEngineException {
    if (structureMapTools.getServices() == null) {
      throw new PathEngineException("Unknown function '" + functionName + "'");
    }
    return structureMapTools.getServices().checkFunction(engine, appContext, functionName, focus, parameters);
  }

  @Override
  public List<Base> executeFunction(FHIRPathEngine engine, Object appContext, List<Base> focus, String functionName, List<List<Base>> parameters) {
    if (structureMapTools.getServices() == null) {
      throw new Error("Not Implemented Yet");
    }
    return structureMapTools.getServices().executeFunction(engine, appContext, focus, functionName, parameters);
  }

  @Override
  public Base resolveReference(FHIRPathEngine engine, Object appContext, String url, Identifier identifier, Base refContext) throws FHIRException {
    // matchbox patch FML resolve() in Bundle #359
    try {
        // a frame of its own (since 7.0.11 a ValidationContext must have one): this isn't a validation, it only resolves in the Bundle
        ValidationContext valContext = new ValidationContext(new org.hl7.fhir.validation.ValidationFrame(new org.hl7.fhir.validation.ValidatorSettings(), new org.hl7.fhir.services.validation.ValidatorSession(), new ArrayList<>()), (Element) refContext);
        Base base = getValidationHostServices().resolveReference(engine, valContext, url, identifier, refContext);
        if (base != null) {
          return base;
        }
    } catch (IOException e) {
        throw new NotImplementedException(
                "Not done yet (FHIRPathHostServices.resolveReference), engine could not be created");
    }
    if (structureMapTools.getServices() == null)
      return null;
    return structureMapTools.getServices().resolveReference(appContext, url);
  }

  private boolean noErrorValidationMessages(List<ValidationMessage> valerrors) {
    boolean ok = true;
    for (ValidationMessage v : valerrors)
      ok = ok && !v.getLevel().isError();
    return ok;
  }

  @Override
  public boolean conformsToProfile(FHIRPathEngine engine, Object appContext, Base item, String url) throws FHIRException {
    // matchbox patch: we need the same conformToProfile context as we have in the matchbox engine
    // (core 7.0.11 throws here, it uses a ValidatingFHIRPathHostServices where it has a validator)
    ch.ahdis.matchbox.engine.MatchboxEngine mbEngine = ((ch.ahdis.matchbox.mappinglanguage.MatchboxStructureMapUtilities) structureMapTools).getEngine();
    org.hl7.fhir.validation.instance.InstanceValidator val;
    List<ValidationMessage> valerrors = new ArrayList<ValidationMessage>();
    org.hl7.fhir.validation.ValidationFrame frame;
    try {
      val = mbEngine.getValidator(FhirFormat.JSON);
      frame = new org.hl7.fhir.validation.ValidationFrame(mbEngine.getValidatorSettings(), new org.hl7.fhir.services.validation.ValidatorSession(), appContext, valerrors);
    } catch (IOException e) {
      throw new FHIRException("Unable to evaluate conformsTo('"+url+"'): the validator could not be created", e);
    }
    if (item instanceof Resource) {
      val.validate(frame, (Resource) item, url);
      return noErrorValidationMessages(valerrors);
    }
    if (item instanceof Element) {
      val.validate(frame, null, (Element) item, url);
      return noErrorValidationMessages(valerrors);
    }
    throw new FHIRException("Unable to evaluate conformsTo('"+url+"'): the item is not an element or a resource");
  }

  @Override
  public ValueSet resolveValueSet(FHIRPathEngine engine, Object appContext, String url) {
	  return structureMapTools.getWorker().findTxResource(ValueSet.class, url, VersionResolutionRules.defaultRule());
  }

  @Override
  public boolean paramIsType(String name, int index) {
    return false;
  }

  @Override
  public Base findContainingResource(Object appContext, Base item) {
    if (item instanceof Element) {
      Element element = (Element) item;
      while (element != null && !(element.isResource() && element.getSpecial() != Element.SpecialElement.CONTAINED)) {
        element = element.getParentForValidator();
      }
      if (element != null) {
        return element;
      }
    }
    if (item instanceof Resource) {
      return item;
    }
    // now it gets hard
    return null; // for now
  }

}
