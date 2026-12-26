/*
* #%L
* Matchbox
* %%
* Copyright (c) 2022- by RALY GmbH. All rights reserved.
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
package ch.ahdis.matchbox.mappinglanguage;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;


import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.services.conformance.profile.ProfileKnowledgeProvider;
import org.hl7.fhir.services.context.ContextUtilities;
import org.hl7.fhir.services.context.IWorkerContext;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.CodeType;
import org.hl7.fhir.model.core.CodeableConcept;
import org.hl7.fhir.model.core.Coding;
import org.hl7.fhir.model.core.ConceptMap;
import org.hl7.fhir.model.core.ConceptMap.ConceptMapGroupComponent;
import org.hl7.fhir.model.core.ConceptMap.SourceElementComponent;
import org.hl7.fhir.model.core.ConceptMap.TargetElementComponent;
import org.hl7.fhir.model.core.Enumerations.ConceptMapRelationship;
import org.hl7.fhir.model.core.Resource;
import org.hl7.fhir.model.core.StringType;
import org.hl7.fhir.model.fml.StructureMap;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.services.fml.ITransformerServices;
import org.hl7.fhir.services.fml.SourceElementComponentWrapper;
import org.hl7.fhir.services.fml.StructureMapTools;
import org.hl7.fhir.services.fml.TransformContext;

import ch.ahdis.matchbox.engine.MatchboxEngine;
import org.jspecify.annotations.Nullable;

/**
 * Class to overwrite translation method to fix certain problems with CDA2FHIR
 * mapping
 */
public class MatchboxStructureMapUtilities extends StructureMapTools {

	private IWorkerContext worker;
	private MatchboxEngine engine;
	private ContextUtilities contextUtilites;
	protected static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(TransformSupportServices.class);

	private void init(IWorkerContext worker, MatchboxEngine engine) {
		this.worker = worker;
		this.engine = engine;
		this.contextUtilites = new ContextUtilities(this.worker);
		super.setDebug(true);
		// resolve() in the Bundle (#359), conformsTo() with the validator and the settings of the engine
		this.setHostServices(new MatchboxFHIRPathHostServices(this, engine));
	}

	public MatchboxStructureMapUtilities(IWorkerContext worker, MatchboxEngine engine) {
		super(worker);
		init(worker, engine);
	}

	public MatchboxStructureMapUtilities(IWorkerContext worker, ITransformerServices services,
			ProfileKnowledgeProvider pkp, MatchboxEngine engine) {
		super(worker, services, pkp);
		init(worker, engine);
	}

	public MatchboxStructureMapUtilities(IWorkerContext worker, ITransformerServices services, MatchboxEngine engine) {
		super(worker, services);
		init(worker, engine);
	}

	@Override
	public @Nullable Base translate(TransformContext context, StructureMap map, Base source, String conceptMapUrl,
			@Nullable String fieldToReturn) throws FHIRException {
		Coding src = new Coding();
		if (source.isPrimitive()) {
			src.setCode(source.primitiveValue());
		} else if ("Coding".equals(source.fhirType())) {
			Base[] b = source.getNamedValue("system", true);
			if (b.length == 1)
				src.setSystem(b[0].primitiveValue());
			b = source.getNamedValue("code", true);
			if (b.length == 1)
				src.setCode(b[0].primitiveValue());
		} else if (source.fhirType().endsWith("CE")) {// else if ("CE".equals(source.fhirType())) {
			Base[] b = source.getNamedValue("codeSystem", true);
			if (b.length == 1)
				src.setSystem(b[0].primitiveValue());
			b = source.getNamedValue("code", true);
			if (b.length == 1)
				src.setCode(b[0].primitiveValue());
		} else
			throw new FHIRException("Unable to translate source " + source.fhirType());

		String su = conceptMapUrl;
		if (conceptMapUrl.equals("http://hl7.org/fhir/ConceptMap/special-oid2uri")) {
			String uri = this.contextUtilites.oid2Uri(src.getCode());
			if (uri == null)
				uri = "urn:oid:" + src.getCode();
			if ("uri".equals(fieldToReturn))
				return new UriType(uri);
			else
				throw new FHIRException("Error in return code");
		} else {
			ConceptMap cmap = null;
			if (conceptMapUrl.startsWith("#")) {
				for (Resource r : map.getContained()) {
					if (r instanceof ConceptMap && (r.getId().equals(conceptMapUrl.substring(1)) || r.getId().equals(conceptMapUrl))) {
						cmap = (ConceptMap) r;
						su = map.getUrl() + "#" + conceptMapUrl;
					}
				}
				if (cmap == null)
					throw new FHIRException("Unable to translate - cannot find map " + conceptMapUrl);
			} else {
				if (conceptMapUrl.contains("#")) {
					String[] p = conceptMapUrl.split("\\#");
					StructureMap mapU = getWorker().fetchResource(StructureMap.class, p[0]);
					for (Resource r : mapU.getContained()) {
						if (r instanceof ConceptMap && r.getId().equals(p[1])) {
							cmap = (ConceptMap) r;
							su = conceptMapUrl;
						}
					}
				}
				if (cmap == null)
					cmap = getWorker().fetchResource(ConceptMap.class, conceptMapUrl);
			}
			Base outcome = null;
			boolean done = false;
			String message = null;
			if (cmap == null) {
				if (getServices() == null)
					message = "No map found for " + conceptMapUrl;
				else {
					outcome = getServices().translate(context.getAppInfo(), src, conceptMapUrl);
					done = true;
				}
			} else {
				List<SourceElementComponentWrapper> list = new ArrayList<SourceElementComponentWrapper>();
				for (ConceptMapGroupComponent g : cmap.getGroupList()) {
					for (SourceElementComponent e : g.getElementList()) {
						String srccode = src.getCode();
						String srcsys = src.getSystem();
						String ecode = e.getCode();
						String gsys = g.getSource();
						log.info("Src: " + srcsys + "#" + srccode + " <-> " + gsys + "#" + ecode);
						if (!src.hasSystem() && srccode.equals(ecode))
							list.add(new SourceElementComponentWrapper(g, e));
						else if (src.hasSystem() && srcsys.equals(gsys) && srccode.equals(ecode))
							list.add(new SourceElementComponentWrapper(g, e));
					}
				}
				if (list.size() == 0)
					done = true;
				else if (list.get(0).getComp().getTargetList().size() == 0)
					message = "Concept map " + su + " found no translation for " + src.getCode();
				else {
					for (TargetElementComponent tgt : list.get(0).getComp().getTargetList()) {
						if (outcome == null && list.get(0).getComp().getTargetList().size() > 1) {
							outcome = new CodeableConcept();
						}
						if (tgt.getRelationship() == null || EnumSet
								.of(ConceptMapRelationship.RELATEDTO, ConceptMapRelationship.EQUIVALENT,
										ConceptMapRelationship.SOURCEISNARROWERTHANTARGET, ConceptMapRelationship.SOURCEISBROADERTHANTARGET)
								.contains(tgt.getRelationship())) {
							if (done && "code".equals(fieldToReturn)) {
								message = "Concept map " + su + " found multiple matches for " + src.getCode();
								done = false;
							} else {
								done = true;
								if (outcome instanceof CodeableConcept) {
									((CodeableConcept) outcome).addCoding(new Coding().setCode(tgt.getCode())
											.setSystem(list.get(0).getGroup().getTarget()).setDisplay(tgt.getDisplay()));
								} else {
									outcome = new Coding().setCode(tgt.getCode()).setSystem(list.get(0).getGroup().getTarget())
											.setDisplay(tgt.getDisplay());
								}
							}
						}
					}
					if (!done)
						message = "Concept map " + su + " found no usable translation for " + src.getCode();
				}
			}
			if (!done)
				throw new FHIRException(message);
			if (outcome == null)
				return null;
//			if ("code".equals(fieldToReturn) && (outcome instanceof Coding))
//				return new CodeType(((Coding) outcome).getCode());
//			else if ("code".equals(fieldToReturn) && (outcome instanceof CodeableConcept)
//					&& ((CodeableConcept) outcome).getCoding().size() > 0)
//				return new CodeType(((CodeableConcept) outcome).getCodingFirstRep().getCode());
//			else
//				return outcome;

			// check if outcome is Coding
			if (outcome instanceof Coding) {
				if ("code".equals(fieldToReturn)) {
					return new CodeType(((Coding) outcome).getCode()).setSystem(((Coding) outcome).getSystem());// new
					// CodeType(((Coding)
					// outcome).getCode());
				} else if ("system".equals(fieldToReturn)) {
					return new StringType(((Coding) outcome).getSystem());
				} else if ("display".equals(fieldToReturn)) {
					return new StringType(((Coding) outcome).getDisplay());
				} else if ("CodeableConcept".equals(fieldToReturn)) {
					return new CodeableConcept(((Coding) outcome));
				}
			}
			// check if outcome is CodeableConcept and size>0
			if ((outcome instanceof CodeableConcept) && ((CodeableConcept) outcome).getCodingList().size() > 0) {
				if ("code".equals(fieldToReturn)) {
					return new CodeType(((CodeableConcept) outcome).getCodingFirstRep().getCode())
							.setSystem(((CodeableConcept) outcome).getCodingFirstRep().getSystem());
				} else if ("system".equals(fieldToReturn)) {
					return new StringType(((CodeableConcept) outcome).getCodingFirstRep().getSystem());
				} else if ("display".equals(fieldToReturn)) {
					return new StringType(((CodeableConcept) outcome).getCodingFirstRep().getDisplay());
				} else if ("Coding".equals(fieldToReturn)) {
					return ((CodeableConcept) outcome).getCodingFirstRep();
				}
			}
			return outcome;
		}
	}

	// getter for engine
	public MatchboxEngine getEngine() {
		return engine;
	}

}
