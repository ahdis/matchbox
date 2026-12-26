package ch.ahdis.matchbox.engine;

/*
 * #%L
 * Matchbox Engine
 * %%
 * Copyright (C) 2022 ahdis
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
import java.util.List;
import org.hl7.fhir.model.core.PackageInformation;
import org.hl7.fhir.services.context.IContextResourceLoaderN;
import ch.ahdis.matchbox.engine.packages.MetadataCoreVersionPinner;
import ch.ahdis.matchbox.engine.packages.LazyTerminologyLoader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.fhir.ucum.UcumEssenceService;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_40_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_43_N;
import org.hl7.fhir.convertors.factory.VersionConvertorFactory_50_N;
import org.hl7.fhir.convertors.loaders.loaderRN.BaseLoaderRN;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.services.context.ContextUtilities;
import org.hl7.fhir.standalone.context.SimpleWorkerContext;
import org.hl7.fhir.standalone.context.SimpleWorkerContext.SimpleWorkerContextBuilder;
import org.hl7.fhir.services.elementmodel.Element;
import org.hl7.fhir.services.elementmodel.Manager;
import org.hl7.fhir.model.utilities.formats.FhirFormat;
import org.hl7.fhir.services.fhirpath.FHIRPathEngine;
import org.hl7.fhir.model.utilities.formats.OutputStyle;
import org.hl7.fhir.model.Base;
import org.hl7.fhir.model.core.Narrative.NarrativeStatus;
import org.hl7.fhir.model.core.Parameters;
import org.hl7.fhir.model.core.StructureDefinition;
import org.hl7.fhir.model.core.StructureDefinition.StructureDefinitionKind;
import org.hl7.fhir.model.fml.StructureMap;
import org.hl7.fhir.model.core.UriType;
import org.hl7.fhir.services.renderers.RendererFactory;
import org.hl7.fhir.services.renderers.utils.RenderingContext;
import org.hl7.fhir.services.renderers.utils.ResourceWrapper;
import org.hl7.fhir.model.utilities.EOperationOutcome;
import org.hl7.fhir.model.utilities.OperationOutcomeUtilities;
import org.hl7.fhir.services.fml.StructureMapTools;
import org.hl7.fhir.services.validation.IResourceValidator;
import org.hl7.fhir.services.validation.IValidationPolicyAdvisor;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.utilities.ByteProvider;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.utilities.Utilities;
import org.hl7.fhir.utilities.VersionUtilities;
import org.hl7.fhir.utilities.settings.FhirSettings;
import org.hl7.fhir.utilities.json.model.JsonObject;
import org.hl7.fhir.utilities.npm.CommonPackages;
import org.hl7.fhir.utilities.npm.FilesystemPackageCacheManager;
import org.hl7.fhir.utilities.npm.NpmPackage;
import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.xhtml.NodeType;
import org.hl7.fhir.utilities.xhtml.XhtmlNode;
import org.hl7.fhir.validation.IgLoader;
import org.hl7.fhir.services.validation.ValidatorSession;
import org.hl7.fhir.validation.ValidationEngine;
import org.hl7.fhir.validation.ValidationFrame;
import org.hl7.fhir.validation.ValidatorSettings;
import org.hl7.fhir.validation.ValidatorUtils;
import org.hl7.fhir.validation.service.PassiveExpiringSessionCache;
import org.hl7.fhir.validation.instance.InstanceValidator;
import org.hl7.fhir.validation.instance.utils.ValidationContext;
import org.hl7.fhir.validation.service.model.InstanceValidatorParameters;

import ch.ahdis.matchbox.engine.cli.VersionUtil;
import ch.ahdis.matchbox.engine.exception.IgLoadException;
import ch.ahdis.matchbox.engine.exception.MatchboxEngineCreationException;
import ch.ahdis.matchbox.engine.exception.TerminologyServerException;
import ch.ahdis.matchbox.mappinglanguage.MatchboxStructureMapUtilities;
import ch.ahdis.matchbox.mappinglanguage.TransformSupportServices;

/**
 * Base Engine providing functionality on top of the ValidationEngine
 *
 * @author oliveregger
 *
 */
public class MatchboxEngine extends ValidationEngine {

	// Current packages that are provided with Matchbox Engine
	public static final String PACKAGE_R4_TERMINOLOGY = "hl7.terminology.r4#7.5.0";
	public static final String PACKAGE_R5_TERMINOLOGY = "hl7.terminology.r5#7.5.0";
	public static final String PACKAGE_R4_UV_EXTENSIONS = "hl7.fhir.uv.extensions.r4#5.4.1";
	public static final String PACKAGE_R5_UV_EXTENSIONS = "hl7.fhir.uv.extensions.r5#5.4.1";
	public static final String PACKAGE_UV_XVER = "hl7.fhir.uv.xver#0.1.0";
	public static final String PACKAGE_UV_XVER54 = "hl7.fhir.uv.xver-r5.r4#0.1.0";
	public static final String PACKAGE_CDA_UV_CORE = "hl7.cda.uv.core#2.0.1-sd-202510-matchbox-patch";

	protected static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MatchboxEngine.class);

	protected Set<String> suppressedWarnInfoPatterns = new HashSet<>(11, 0.75f); // For 8 elements
	protected PassiveExpiringSessionCache sessionCache = new PassiveExpiringSessionCache();

	/**
	 * The suppressed warning/information-level patterns, compiled, and the patterns they were compiled from.
	 */
	private record CompiledPatterns(Set<String> source, List<Pattern> patterns) {}

	private volatile CompiledPatterns compiledSuppressedWarnInfoPatterns = new CompiledPatterns(Set.of(), List.of());

	/**
	 * The default number of resources that {@link #fetch} keeps converted to the element model, per engine.
	 */
	public static final int DEFAULT_FETCH_CACHE_SIZE = ValidationEngine.DEFAULT_FETCH_CACHE_MAX_SIZE;

	/**
	 * The default number of rules a transform can run, the default of org.hl7.fhir.core ({@code StructureMapTools}
	 * has it as a literal, {@code Issue731Test} checks that they are the same).
	 */
	public static final long DEFAULT_TRANSFORM_MAX_RULES = 1_000_000;

	/**
	 * The default time a transform can take (ms), the default of org.hl7.fhir.core ({@code StructureMapTools}).
	 */
	public static final long DEFAULT_TRANSFORM_MAX_EXECUTION_MILLIS = org.hl7.fhir.utilities.ExecutionLimits.DEFAULT_MAX_MILLIS;

	/**
	 * The most rules a transform can run, 0 or less for no limit (#731).
	 */
	private volatile long transformMaxRules = DEFAULT_TRANSFORM_MAX_RULES;

	/**
	 * The longest a transform can take (ms), including the FHIRPath it runs, 0 or less for no limit (#731).
	 */
	private volatile long transformMaxExecutionMillis = DEFAULT_TRANSFORM_MAX_EXECUTION_MILLIS;

	/**
	 * The terminology ecosystem (tx-reg) to use with a terminology server, which routes the requests for a code system
	 * to the server that knows it (e.g. the Swiss SNOMED CT edition to tx.fhir.ch): the HL7 ecosystem for tx.fhir.org,
	 * none for other servers or if {@code useEcosystem} is false. Since FHIR Core 7.0.4 the ecosystem is only used
	 * with {@code https://tx.fhir.org}, the matchbox configurations use {@code http://tx.fhir.org}, which got no
	 * ecosystem anymore.
	 */
	public static @Nullable String getTxEcosystem(final @Nullable String txServer, final boolean useEcosystem) {
		if (!useEcosystem || txServer == null) {
			return null;
		}
		final String server = txServer.startsWith("http://tx.fhir.org")
			? "https://" + txServer.substring("http://".length())
			: txServer;
		return FhirSettings.getDefaultTxEcosystemFor(server);
	}

	/**
	 * The terminology cache path for a context that doesn't need cached terminology results: an in-memory cache,
	 * instead of reading the content of the shared default cache folder ([tmp]/default-tx-cache) into memory (#618).
	 */
	private static final String NO_TX_CACHE_FOLDER = "n/a";

	static protected ValidationEngine nullEngine;

	/**
	 * The context to parse FML with. Parsing uses the context only to parse the FHIRPath expressions, which doesn't
	 * need any definitions, so it's an empty R5 context instead of one with the R5 core package (#618).
	 */
	static protected SimpleWorkerContext fmlParseContext;


	static {
			try {
				nullEngine = new ValidationEngineBuilder().withTerminologyCachePath(NO_TX_CACHE_FOLDER).fromNothing();
				fmlParseContext = new SimpleWorkerContextBuilder(org.hl7.fhir.model.ModelContext.fullCoreContext()).withTerminologyCachePath(NO_TX_CACHE_FOLDER).fromNothing();
		} catch (IOException e) {
				log.error("problem with initializing", e);
		}
	};

	private Parameters makeExpProfile() {
		Parameters ep = new Parameters();
		ep.addParameter("profile-url", "http://hl7.org/fhir/ExpansionProfile/dc8fd4bc-091a-424a-8a3b-6198ef146891"); // change this to blow the cache
		// all defaults....
		return ep;
	  }

	public MatchboxEngine(SimpleWorkerContext context) throws FHIRException, IOException  {
			super(nullEngine);
			setContext(context);
			this.setVersion(context.getFHIRVersion());
	    context.setCanNoTS(true);

	    NpmPackage npmX = getPcm().loadPackage(CommonPackages.ID_XVER, CommonPackages.VER_XVER);
	    context.loadFromPackage(npmX, null);

	    this.setIgLoader(new IgLoader(this.getPcm(), this.getContext(), this.getVersion(), this.isDebug()));
	    try {
	        ClassLoader classLoader = ValidationEngine.class.getClassLoader();
	        InputStream ue = classLoader.getResourceAsStream("ucum-essence.xml");
	        context.setUcumService(new UcumEssenceService(ue));
	      } catch (Exception e) {
	        throw new FHIRException("Error loading UCUM from embedded ucum-essence.xml: "+e.getMessage(), e);
	      }
  	  context.setExpansionParameters(makeExpProfile());
      FHIRPathEngine fhirPathEngine = new FHIRPathEngine(context);
      fhirPathEngine.setAllowDoubleQuotes(false);
      this.setFhirPathEngine(fhirPathEngine);
  		try {
  			this.setPcm(new FilesystemPackageCacheManager.Builder()
								.withCacheFolder(this.getPcm().getFolder())
								.build());
  		} catch (final IOException e) {
  			throw new MatchboxEngineCreationException(e);
  		}
	}

	/**
	 * Creates a copy of an engine, e.g. to load an IG into it without changing the original. The copy has its own
	 * terminology cache, in memory only: call {@link #useTxCacheFolder(String)} on the copy to keep it in a folder.
	 *
	 * @param other the engine to copy
	 */
	public MatchboxEngine(final ValidationEngine other) throws FHIRException, IOException {
		super(other);
		if (other instanceof MatchboxEngine) {
				MatchboxEngine otherMatchboxEngine = (MatchboxEngine) other;
				this.sessionCache = otherMatchboxEngine.sessionCache;
				this.suppressedWarnInfoPatterns = new HashSet<>(otherMatchboxEngine.suppressedWarnInfoPatterns);
				this.transformMaxRules = otherMatchboxEngine.transformMaxRules;
				this.transformMaxExecutionMillis = otherMatchboxEngine.transformMaxExecutionMillis;
		}
		// Create a new IgLoader, otherwise the context is desynchronized between the loader and the engine
		this.setIgLoader(new IgLoader(this.getPcm(), this.getContext(), this.getVersion(), this.isDebug()));
		try {
			this.setPcm(new FilesystemPackageCacheManager.Builder()
								.withCacheFolder(this.getPcm().getFolder())
								.build());
		} catch (final IOException e) {
			throw new MatchboxEngineCreationException(e);
		}
	}


	/**
	 * Builder class to instantiate a MappingEngine
	 *
	 * @author oliveregger, ahdis ag
	 *
	 */
	public static class MatchboxEngineBuilder extends ValidationEngineBuilder {

		/**
		 * The terminology server to use. {@code null} means no server will be used.
		 */
		private @Nullable String txServer = null;

		/**
		 * The filesystem package cache mode.
		 */
		private FilesystemPackageCacheMode packageCacheMode = FilesystemPackageCacheMode.USER;

		/**
		 * The filesystem package cache path if FilesystemPackageCacheMode.CUSTOM, or {@code null}.
		 */
		private @Nullable String packageCachePath = null;

		/**
		 * The FHIR version to use.
		 */
		private FhirPublication fhirVersion = FhirPublication.R4;


		/**
		 * Creates an empty builder instance
		 */
		public MatchboxEngineBuilder() {
		}

		/**
		 * Sets the terminology server. Use {@code null} to disable the use of a terminology server.
		 *
		 * @param txServer The URL of the terminology server or {@code null}.
		 */
		public void setTxServer(final @Nullable String txServer) {
			this.txServer = txServer;
		}

		/**
		 * Sets the mode of the filesystem package cache manager. It controls where the package will be stored on the
		 * filesystem:
		 * <ul>
		 *    <li>{@code USER}: {USER HOME}/.fhir/packages</li>
		 *    <li>{@code SYSTEM}: /var/lib/.fhir/packages</li>
		 *    <li>{@code TESTING}: {TMP}/.fhir/packages</li>
		 * </ul>
		 *
		 *
		 * @see FilesystemPackageCacheManager.Builder for details.
		 * @param packageCacheMode The mode of the filesystem package cache manager.
		 */
		public void setPackageCacheMode(final FilesystemPackageCacheMode packageCacheMode) {
			this.packageCacheMode = packageCacheMode;
		}

		/**
		 * Sets the custom path of the package cache.
		 * @param packageCachePath The package cache path.
		 */
		public void setPackageCachePath(final String packageCachePath) {
			this.packageCacheMode = FilesystemPackageCacheMode.CUSTOM;
			this.packageCachePath = packageCachePath;
		}

		/**
		 * Returns a FHIR R4 engine configured with hl7 terminology
		 *
		 * @return
		 * @throws MatchboxEngineCreationException
		 */
		public MatchboxEngine getEngineR4() throws MatchboxEngineCreationException {
			log.info("Initializing Matchbox Engine (FHIR R4 with terminology provided in classpath)");
			log.info(VersionUtil.getPoweredBy());
			final MatchboxEngine engine ;
			try {
					engine = new MatchboxEngine(createCoreWorkerContext("/hl7.fhir.r4.core.tgz", "4.0.1"));
			}
			catch (final Exception e) { throw new MatchboxEngineCreationException(e); }
			log.info("loaded hl7.fhir.r4.core#4.0.1 from classpath");
			engine.setVersion(FhirPublication.R4.toCode());
			try {
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_R4_TERMINOLOGY));
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_R4_UV_EXTENSIONS));
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_UV_XVER));
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_UV_XVER54));
			} catch (final IOException e) {
				throw new IgLoadException(e);
			}
			if (this.txServer == null) {
				engine.getContext().setCanRunWithoutTerminology(true);
				engine.getContext().setNoTerminologyServer(true);
			} else {
				engine.getContext().setCanRunWithoutTerminology(false);
				engine.getContext().setNoTerminologyServer(false);
				try {
					engine.setTerminologyServer(this.txServer, null, FhirPublication.R4, getTxEcosystem(this.txServer, true));
				} catch (final Exception e) {
					throw new TerminologyServerException(e);
				}
			}
			engine.getContext().setPackageTracker(engine);
			engine.setPcm(this.getFilesystemPackageCacheManager());
			engine.setPolicyAdvisor(new ValidationPolicyAdvisor(ReferenceValidationPolicy.CHECK_VALID, null));
			engine.getDefaultInstanceValidatorParameters().setAllowExampleUrls(true);
			log.info("engine R4 initialized");
			return engine;
		}

		/**
		 * Returns a FHIR R4B engine configured with hl7 terminology
		 *
		 * @return
		 * @throws MatchboxEngineCreationException
		 */
		public MatchboxEngine getEngineR4B() throws MatchboxEngineCreationException {
			log.info("Initializing Matchbox Engine (FHIR R4B with terminology provided in classpath)");
			log.info(VersionUtil.getPoweredBy());
			final MatchboxEngine engine ;
			try { engine = new MatchboxEngine(createCoreWorkerContext("/hl7.fhir.r4b.core.tgz", "4.3.0"));
			}
			catch (final Exception e) { throw new MatchboxEngineCreationException(e); }
			log.info("loaded hl7.fhir.r4b.core#4.3.0 from classpath");
			engine.setVersion(FhirPublication.R4B.toCode());
			try {
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_R4_TERMINOLOGY));
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_R4_UV_EXTENSIONS));
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_UV_XVER));
			} catch (final IOException e) {
				throw new IgLoadException(e);
			}
			if (this.txServer == null) {
				engine.getContext().setCanRunWithoutTerminology(true);
				engine.getContext().setNoTerminologyServer(true);
			} else {
				engine.getContext().setCanRunWithoutTerminology(false);
				engine.getContext().setNoTerminologyServer(false);
				try {
					engine.setTerminologyServer(this.txServer, null, FhirPublication.R4, getTxEcosystem(this.txServer, true));
				} catch (final Exception e) {
					throw new TerminologyServerException(e);
				}
			}
			engine.getContext().setPackageTracker(engine);
			engine.setPcm(this.getFilesystemPackageCacheManager());
			engine.setPolicyAdvisor(new ValidationPolicyAdvisor(ReferenceValidationPolicy.CHECK_VALID, null));
			engine.getDefaultInstanceValidatorParameters().setAllowExampleUrls(true);
			log.info("engine R4B initialized");
			return engine;
		}

		/**
		 * Returns a FHIR R5 engine configured with hl7 terminology
		 *
		 * @return
		 * @throws MatchboxEngineCreationException
		 */
		public MatchboxEngine getEngineR5() throws MatchboxEngineCreationException {
			log.info("Initializing Matchbox Engine (FHIR R5 with terminology provided in classpath)");
			log.info(VersionUtil.getPoweredBy());
			final MatchboxEngine engine;
			try { engine = new MatchboxEngine(createR5WorkerContext());
			}
			catch (final Exception e) { throw new MatchboxEngineCreationException(e); }
			log.info("loaded hl7.fhir.r5.core#5.0.0 from classpath");
			engine.setVersion(FhirPublication.R5.toCode());
			try {
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_R5_TERMINOLOGY));
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_R5_UV_EXTENSIONS));
				engine.loadPackage(this.getNpmPackageStream(PACKAGE_UV_XVER));
			} catch (final IOException e) {
				throw new IgLoadException(e);
			}
			if (this.txServer == null) {
				engine.getContext().setCanRunWithoutTerminology(true);
				engine.getContext().setNoTerminologyServer(true);
			} else {
				engine.getContext().setCanRunWithoutTerminology(false);
				engine.getContext().setNoTerminologyServer(false);
				try {
					engine.setTerminologyServer(this.txServer, null, FhirPublication.R5, getTxEcosystem(this.txServer, true));
				} catch (final Exception e) {
					throw new TerminologyServerException(e);
				}
			}
			engine.setPolicyAdvisor(new ValidationPolicyAdvisor(ReferenceValidationPolicy.CHECK_VALID, null));
			engine.getDefaultInstanceValidatorParameters().setAllowExampleUrls(true);

			engine.getContext().setPackageTracker(engine);
			engine.setPcm(this.getFilesystemPackageCacheManager());
			log.info("engine R5 initialized");
			return engine;
		}

		/**
		 * Returns empty engine
		 *
		 * @return
		 * @throws MatchboxEngineCreationException
		 */
		public MatchboxEngine getEngine() throws MatchboxEngineCreationException {
			log.info("Initializing Matchbox Engine");
			log.info(VersionUtil.getPoweredBy());
			final MatchboxEngine engine;
			try { engine = new MatchboxEngine(this.fromNothing()); }
			catch (final IOException e) { throw new MatchboxEngineCreationException(e); }
			engine.setVersion(this.fhirVersion.toCode());
			engine.getContext().setAllowLoadingDuplicates(false);
			if (this.txServer == null) {
				engine.getContext().setCanRunWithoutTerminology(true);
				engine.getContext().setNoTerminologyServer(true);
			} else {
				engine.getContext().setCanRunWithoutTerminology(false);
				engine.getContext().setNoTerminologyServer(false);
				try {
					engine.setTerminologyServer(this.txServer, null, this.fhirVersion, getTxEcosystem(this.txServer, true));
				} catch (final Exception e) {
					throw new TerminologyServerException(e);
				}
			}
			engine.getContext().setPackageTracker(engine);
			engine.setPcm(this.getFilesystemPackageCacheManager());
			engine.setPolicyAdvisor(new ValidationPolicyAdvisor(ReferenceValidationPolicy.CHECK_VALID, null));
			engine.getDefaultInstanceValidatorParameters().setAllowExampleUrls(true);
			return engine;
		}

		@Override
		public ValidationEngine fromNothing() throws MatchboxEngineCreationException {
			try {
				return super.fromNothing();
			} catch (final IOException e) {
				throw new MatchboxEngineCreationException(e);
			}
		}

		@Override
		public ValidationEngine fromSource(String src) throws URISyntaxException {
			try {
				return super.fromSource(src);
			} catch (final IOException e) {
				throw new MatchboxEngineCreationException(e);
			}
	    }

		public MatchboxEngineBuilder withVersion(final String version) {
			super.withVersion(version);
			this.fhirVersion = FhirPublication.fromCode(version);
			return this;
		}

		private FilesystemPackageCacheManager getFilesystemPackageCacheManager() throws MatchboxEngineCreationException {
			try {
				return switch(this.packageCacheMode) {
					case USER -> new FilesystemPackageCacheManager.Builder().build();
					case SYSTEM -> new FilesystemPackageCacheManager.Builder().withSystemCacheFolder().build();
					case TESTING -> new FilesystemPackageCacheManager.Builder().withTestingCacheFolder().build();
					case CUSTOM ->
						new FilesystemPackageCacheManager.Builder().withCacheFolder(this.packageCachePath).build();
				};
			} catch (final IOException e) {
				throw new MatchboxEngineCreationException(e);
			}
		}

		private InputStream getNpmPackageStream(final String packageName) {
			log.info("loaded "+packageName+" from classpath");
			return Objects.requireNonNull(getClass().getResourceAsStream("/%s.tgz".formatted(packageName)));
		}

		/**
		 * Remove old StructureMaps from the context, especially from PACKAGE_R4_UV_EXTENSIONS which are replaced by
		 * newer versions from PACKAGE_UV_XVER
		 * @param engine
		 */
		private void removeStructureMaps(final MatchboxEngine engine) {
			for (final StructureMap map : engine.getContext().fetchResourcesByType(StructureMap.class)) {
				engine.getContext().dropResource(map);
			}
		}
	}

	/**
	 * The core loader of the resources of a package of a FHIR version, without parsing their narrative, which the
	 * worker context doesn't need (#614).
	 */
	private static @Nullable BaseLoaderRN loaderForVersion(final @Nullable String fhirVersion) {
		final BaseLoaderRN loader = ValidatorUtils.loaderForVersion(org.hl7.fhir.model.ModelContext.fullCoreContext(), fhirVersion);
		if (loader != null) {
			loader.setSkipNarrative(true);
		}
		return loader;
	}

	public static SimpleWorkerContext createR5WorkerContext() throws IOException {
		return createCoreWorkerContext("/hl7.fhir.r5.core.tgz", "5.0.0");
	}

	/**
	 * Creates a worker context with a FHIR core package from the classpath. Its terminology resources are loaded lazily
	 * (see {@link LazyTerminologyLoader}) and pinned to the core versions when they're parsed, like
	 * SimpleWorkerContext.finishLoading() pins them when it parses them all.
	 */
	public static SimpleWorkerContext createCoreWorkerContext(final String packageResource,
																				 final String fhirVersion) throws IOException {
		final NpmPackage pi = NpmPackage.fromPackage(MatchboxEngine.class.getResourceAsStream(packageResource));
		final IContextResourceLoaderN loader = loaderForVersion(fhirVersion);
		final SimpleWorkerContext context = new SimpleWorkerContextBuilder(org.hl7.fhir.model.ModelContext.fullCoreContext())
			.fromPackage(pi, LazyTerminologyLoader.withoutLazyLoadedTypes(loader), false);
		final MetadataCoreVersionPinner pinner = new MetadataCoreVersionPinner(context);
		LazyTerminologyLoader.registerProxies(context, pi, new PackageInformation(pi, true), loader, pinner);
		// finishLoading() pinned the StructureDefinitions before the ValueSets were registered, pin their bindings now
		pinner.pinCoreVersions(List.of(), List.of(), context.listStructures());
		return context;
	}

	/**
	 * A safe getter for the PCM. It has been created in the constructor, so it should be safe to access.
	 */
	@Override
	public FilesystemPackageCacheManager getPcm() {
		try {
			return super.getPcm();
		} catch (final IOException e) {
			// This should not happen, we initialize the package cache manager in the constructor
			throw new RuntimeException(e);
		}
	}

	/**
	 * Transforms an input with the map identified by the uri to the output defined
	 * by the map
	 *
	 * @param input     content to be transformed
	 * @param inputJson true if input is in json (if false xml is expected)
	 * @param mapUri    canonical url of StructureMap
	 * @return FHIR resource
	 * @throws FHIRException FHIR Exception
	 * @throws IOException   IO Exception
	 */
	public Resource transformToFhir(String input, boolean inputJson, String mapUri) throws FHIRException, IOException {
		String transformedXml = transform(input, inputJson, mapUri, false, null);
		return new org.hl7.fhir.r4.formats.XmlParser().parse(transformedXml);
	}

	/**
	 * Transforms an input with the map identified by the uri to the output defined
	 * by the map
	 *
	 * @param input     content to be transformed
	 * @param inputJson true if input is in json (if false xml is expected)
	 * @param mapUri    canonical url of StructureMap
	 * @param traceToParameter if the transformation debug log should be traced to a parameter
	 * @return FHIR resource
	 * @throws FHIRException FHIR Exception
	 * @throws IOException   IO Exception
	 */
	public Resource transformToFhir(String input, boolean inputJson, String mapUri, Parameters.@Nullable ParametersParameterComponent traceToParameter) throws FHIRException, IOException {
		String transformedXml = transform(input, inputJson, mapUri, false, traceToParameter);
		return new org.hl7.fhir.r4.formats.XmlParser().parse(transformedXml);
	}

		/**
	 * Transforms an input with the map identified by the uri to the output defined
	 * by the map
	 *
	 * @param input      source in UTF-8 format
	 * @param inputJson  if input is in json (or xml)
	 * @param mapUri     map to use for transformation
	 * @param outputJson if output is formatted as json (or xml)
	 * @return transformed input as string
	 * @throws FHIRException FHIR Exception, e.g. if the StructureMap isn't found
	 * @throws IOException   IO Exception
	 */
	public String transform(String input, boolean inputJson, String mapUri, boolean outputJson)
			throws FHIRException, IOException {
		return transform(input, inputJson, mapUri, outputJson, null);
	}

	/**
	 * Transforms an input with the map identified by the uri to the output defined
	 * by the map
	 *
	 * @param input      source in UTF-8 format
	 * @param inputJson  if input is in json (or xml)
	 * @param mapUri     map to use for transformation
	 * @param outputJson if output is formatted as json (or xml)
	 * @param traceToParameter if the transformation debug log should be traced to a parameter
	 * @return transformed input as string
	 * @throws FHIRException FHIR Exception, e.g. if the StructureMap isn't found
	 * @throws IOException   IO Exception
	 */
	public String transform(String input, boolean inputJson, String mapUri, boolean outputJson, Parameters.@Nullable ParametersParameterComponent traceToParameter)
			throws FHIRException, IOException {
		log.debug("Start transform: {}", mapUri);

		SimpleWorkerContext context = this.getContext();
		StructureMap map = context.fetchResource(StructureMap.class, mapUri, org.hl7.fhir.model.core.VersionResolutionRules.defaultRule());
		// fetchResource can return null in some cases, despite what the IDE may tell. Let's silence it:
		// noinspection ConstantValue
		if (map == null) {
			throw new FHIRException("Unable to find StructureMap " + mapUri);
		}

		String fhirVersionTarget = getFhirVersion(getCanonicalFromStructureMap(map, StructureMap.StructureMapModelModeVS.TARGET));
		if (fhirVersionTarget !=null && (fhirVersionTarget.startsWith("4.0") || fhirVersionTarget.startsWith("4.3") || fhirVersionTarget.startsWith("5.0"))  && !fhirVersionTarget.equals(this.getVersion().substring(0, 3))) {
			log.debug("Loading additional FHIR version for Target into context {}", fhirVersionTarget);
			context = getContextForFhirVersion(fhirVersionTarget);
			if (context == null) {
				throw new FHIRException("Unable to load context for FHIR version " + fhirVersionTarget);
			}
		}

		Element transformed = transform(ByteProvider.forBytes(input.getBytes(StandardCharsets.UTF_8)), (inputJson ? FhirFormat.JSON : FhirFormat.XML),
												  mapUri, context, traceToParameter);
		ByteArrayOutputStream boas = new ByteArrayOutputStream();
		if (outputJson)
			new org.hl7.fhir.services.elementmodel.JsonParser(context).compose(transformed, boas,
					OutputStyle.PRETTY,
					null);
		else
			new org.hl7.fhir.services.elementmodel.XmlParser(context).compose(transformed, boas,
					OutputStyle.PRETTY,
					null);
		String result = boas.toString();
		boas.close();
		log.debug("Transform finished: {}", mapUri);
		return result;
	}

	/**
	 * Adapted transform operation from Validation Engine to use patched
	 * MatchboxStructureMapUtilities
	 */
	public org.hl7.fhir.services.elementmodel.Element transform(final ByteProvider source,
																			final FhirFormat cntType,
																			final String mapUri,
																			final @Nullable SimpleWorkerContext targetContext,
																			Parameters.@Nullable ParametersParameterComponent traceToParameter)
			throws FHIRException, IOException {
		SimpleWorkerContext context = this.getContext();
		assert context != null;

		// usual case is that source and target are in the same FHIR version as in the context, however it could be that either source or target are in a different FHIR version
		// if this is the case we do lazy loading of the additional FHIR version into the context

		StructureMap map = context.fetchResource(StructureMap.class, mapUri, org.hl7.fhir.model.core.VersionResolutionRules.defaultRule());
		// fetchResource can return null in some cases, despite what the IDE may tell. Let's silence it:
		// noinspection ConstantValue
		if (map == null) {
			throw new FHIRException("Unable to find StructureMap " + mapUri);
		}
		String canonicalSource = getCanonicalFromStructureMap(map, StructureMap.StructureMapModelModeVS.SOURCE);

		String fhirVersionSource = getFhirVersion(canonicalSource);
		if (fhirVersionSource !=null &&  (fhirVersionSource.startsWith("4.0") || fhirVersionSource.startsWith("4.3") || fhirVersionSource.startsWith("5.0")) && !fhirVersionSource.equals(this.getVersion().substring(0,3))) {
			log.info("Loading additional FHIR version for Source into context " + fhirVersionSource);
			context = getContextForFhirVersion(fhirVersionSource);
			if (context == null) {
				throw new FHIRException("Unable to load context for FHIR version " + fhirVersionSource);
			}
		}

		org.hl7.fhir.services.elementmodel.ParserBase parser = Manager.makeParser(context, cntType);
		StructureDefinition sd = context.fetchResource(StructureDefinition.class, canonicalSource,
																		org.hl7.fhir.model.core.VersionResolutionRules.defaultRule());
		// fetchResource can return null in some cases, despite what the IDE may tell. Let's silence it:
		// noinspection ConstantValue
		if (sd == null) {
			throw new FHIRException("Unable to find source StructureDefinition " + canonicalSource);
		}
		if (sd.getKind() == StructureDefinitionKind.LOGICAL) {
			parser.setLogical(sd);
		}
		org.hl7.fhir.services.elementmodel.Element src = parser.parseSingle(new ByteArrayInputStream(source.getBytes()), null);
		return transform(src, mapUri, targetContext, traceToParameter);
	}

	/**
	 * Adapted transform operation from Validation Engine to use patched
	 * MatchboxStructureMapUtilities
	 */
	public @Nullable SimpleWorkerContext getContextForFhirVersion(String fhirVersion)
			throws FHIRException, IOException {
		SimpleWorkerContext contextForFhirVersion = null;
		if (fhirVersion.startsWith("4.0")) {
			ValidationEngine engine = sessionCache.fetchSessionValidatorEngine(fhirVersion.substring(0,3));
			if (engine == null) {
				engine = new MatchboxEngineBuilder().getEngineR4();
				sessionCache.cacheSession(fhirVersion.substring(0,3), engine);
			}
			contextForFhirVersion = engine.getContext();
			}
		if (fhirVersion.startsWith("4.3")) {
			ValidationEngine engine = sessionCache.fetchSessionValidatorEngine(fhirVersion.substring(0,3));
			if (engine == null) {
				engine = new MatchboxEngineBuilder().getEngineR4B();
				sessionCache.cacheSession(fhirVersion.substring(0,3), engine);
			}
			contextForFhirVersion = engine.getContext();
		}
		if (fhirVersion.startsWith("5.0")) {
			ValidationEngine engine = sessionCache.fetchSessionValidatorEngine(fhirVersion.substring(0,3));
			if (engine == null) {
				engine = new MatchboxEngineBuilder().getEngineR5();
				sessionCache.cacheSession(fhirVersion.substring(0,3), engine);
			}
			contextForFhirVersion = engine.getContext();
			}
		if (contextForFhirVersion != null) {
			// we need to copy now all StructureDefinitions from this Version to the new context
			// check first if they are not already defined
			if (this.getContext().fetchResource(StructureDefinition.class,
															"http://hl7.org/fhir/"+fhirVersion.substring(0,3)+"/StructureDefinition" +
																"/StructureDefinition", org.hl7.fhir.model.core.VersionResolutionRules.defaultRule()) == null) {
				int len = "http://hl7.org/fhir/".length();
				for (StructureDefinition sd : contextForFhirVersion.listStructures()) {
					if (sd.getUrl().startsWith("http://hl7.org/fhir/") && sd.getKind()!=null  && sd.getKind() != StructureDefinition.StructureDefinitionKind.LOGICAL && !"Extensions".equals(sd.getType())) {
						if (!Character.isDigit(sd.getUrl().charAt(len))) {
  						StructureDefinition sdn = sd.copy(Base.COPY_NOTHING);
  						sdn.setUrl(sdn.getUrl().replace("http://hl7.org/fhir/", "http://hl7.org/fhir/"+fhirVersion.substring(0,3)+"/"));
  						sdn.addExtension().setUrl("http://hl7.org/fhir/StructureDefinition/elementdefinition-namespace")
  						  .setValue(new UriType("http://hl7.org/fhir"));
  						this.getContext().cacheResource(sdn);
						}
					}
				}
			}
		}
		return contextForFhirVersion;
	}

	/**
	 * Adapted transform operation from Validation Engine to use patched
	 * MatchboxStructureMapUtilities
	 * @param src
	 * @param mapUri
	 * @return
	 * @throws FHIRException
	 * @throws IOException
	 */
	public org.hl7.fhir.services.elementmodel.Element transform(org.hl7.fhir.services.elementmodel.Element src,  String mapUri, @Nullable SimpleWorkerContext targetContext, Parameters.@Nullable ParametersParameterComponent traceToParameter)
			throws FHIRException, IOException {
		SimpleWorkerContext context = this.getContext();
		List<Base> outputs = new ArrayList<>();
		TransformSupportServices tss = new TransformSupportServices(targetContext!=null ? targetContext : context, outputs);
		tss.setTraceToParameter(traceToParameter);
		StructureMapTools scu = new MatchboxStructureMapUtilities(context, tss, this);
		this.applyTransformLimits(scu);
		StructureMap map = context.fetchResource(StructureMap.class, mapUri, org.hl7.fhir.model.core.VersionResolutionRules.defaultRule());
		// fetchResource can return null in some cases, despite what the IDE may tell. Let's silence it:
		// noinspection ConstantValue
		if (map == null) {
			log.error("Unable to find map " + mapUri + " (Known Maps = " + context.listMapUrls() + ")");
			throw new FHIRException("Unable to find map " + mapUri + " (Known Maps = " + context.listMapUrls() + ")");
		}
		// hasDate(): getDateElement() would add an empty date to the map, which is shared by the requests
		log.debug("Using map {}{}", map.getVersionedUrl(), map.hasDate() ?
			" (" + map.getDateElement().asStringValue() + ")" : "");

		org.hl7.fhir.services.elementmodel.Element resource = getTargetResourceFromStructureMap(map, targetContext);

		this.getValidator(null).resolveReferencesInBundle(src);

		scu.transform(null, src, map, resource);
		resource.populatePaths(null);
		return resource;
	}

	/**
	 * Sets the limits of this engine on a transform (#731).
	 */
	private void applyTransformLimits(final StructureMapTools scu) {
		scu.setMaxRules(this.transformMaxRules);
		scu.setMaxExecutionMillis(this.transformMaxExecutionMillis);
	}

	/**
	 * The transform of {@link ValidationEngine}, which {@code transform(String, String)} (the CLI) and
	 * {@code transform(byte[], FhirFormat, String, FhirFormat)} call too, with the limits of this engine (#731). A copy of
	 * {@code ValidationEngine.transform(ByteProvider, FhirFormat, String)} of org.hl7.fhir.core 7.0.11 (see
	 * udpatecoreversion.md), with the core {@code StructureMapTools}, not {@link MatchboxStructureMapUtilities}.
	 */
	@Override
	public org.hl7.fhir.services.elementmodel.Element transform(final ByteProvider source,
																			final FhirFormat cntType,
																			final String mapUri) throws FHIRException, IOException {
		final SimpleWorkerContext context = this.getContext();
		final CoreTransform transform = this.prepareCoreTransform(mapUri);
		final StructureDefinition sourceSD = getSourceResourceFromStructureMap(transform.scu(), transform.map());
		final org.hl7.fhir.services.elementmodel.ParserBase parser = Manager.makeParser(context, cntType);
		if (sourceSD.getKind() == StructureDefinitionKind.LOGICAL) {
			parser.setLogical(sourceSD);
		}
		final org.hl7.fhir.services.elementmodel.Element src = parser.parseSingle(new ByteArrayInputStream(source.getBytes()), null);
		final org.hl7.fhir.services.elementmodel.Element resource = transform.run(src);
		resource.populatePaths(null);
		return resource;
	}

	/**
	 * A transform with the core {@code StructureMapTools}, as {@link ValidationEngine} runs it, with the limits of this
	 * engine.
	 */
	private record CoreTransform(SimpleWorkerContext context, StructureMapTools scu, StructureMap map) {
		/** Transforms the source into a new target. */
		org.hl7.fhir.services.elementmodel.Element run(final org.hl7.fhir.services.elementmodel.Element src) {
			final org.hl7.fhir.services.elementmodel.Element target = Manager.build(this.context, this.scu.getTargetType(this.map));
			this.scu.transform(null, src, this.map, target);
			return target;
		}
	}

	/**
	 * The part that {@code ValidationEngine.transform(ByteProvider, FhirFormat, String)} and
	 * {@code ValidationEngine.transformVersion} of org.hl7.fhir.core 7.0.11 share: the core {@code StructureMapTools}
	 * with host services that can validate ({@code conformsTo()}), here with the limits of this engine, and the map.
	 */
	private CoreTransform prepareCoreTransform(final String mapUri) {
		final SimpleWorkerContext context = this.getContext();
		final List<Base> outputs = new ArrayList<>();
		final StructureMapTools scu = org.hl7.fhir.validation.ValidatingFHIRPathHostServices.attachTo(new StructureMapTools(context,
			new org.hl7.fhir.validation.TransformSupportServices(outputs, this.getMapLog(), context)));
		this.applyTransformLimits(scu);
		final StructureMap map = context.fetchResource(StructureMap.class, mapUri, org.hl7.fhir.model.core.VersionResolutionRules.defaultRule());
		if (map == null) {
			throw new Error("Unable to find map " + mapUri + " (Known Maps = " + context.listMapUrls() + ")");
		}
		return new CoreTransform(context, scu, map);
	}

	/**
	 * A copy of the private {@code ValidationEngine.getSourceResourceFromStructureMap} of org.hl7.fhir.core 7.0.11.
	 */
	private static StructureDefinition getSourceResourceFromStructureMap(final StructureMapTools scu, final StructureMap map) {
		StructureMap.StructureMapGroupComponent g = map.getGroupList().get(0);
		int count = 0;
		for (StructureMap.StructureMapGroupInputComponent inp : g.getInputList()) {
			if (inp.getMode() == StructureMap.StructureMapInputModeVS.SOURCE)
				count++;
		}
		if (count > 1)
			throw new org.hl7.fhir.exceptions.DefinitionException("This engine does not support multiple source inputs");
		return scu.getSourceType(map);
	}

	/**
	 * Converts a resource to another FHIR version (the CLI's {@code -to-version}), with the limits of this engine when it
	 * converts with the StructureMaps of {@code hl7.fhir.xver.r4} (#731). A copy of
	 * {@code ValidationEngine.transformVersion} of org.hl7.fhir.core 7.0.11 (see udpatecoreversion.md).
	 */
	@Override
	public byte[] transformVersion(final String source, final String targetVer, final FhirFormat format,
											 final Boolean canDoNative) throws FHIRException, IOException, Exception {
		final SimpleWorkerContext context = this.getContext();
		final String version = this.getVersion();
		final org.hl7.fhir.validation.Content cnt = this.getIgLoader().loadContent(source, "validate", false, true);
		final org.hl7.fhir.services.elementmodel.Element src = Manager.parseSingle(context,
			new ByteArrayInputStream(cnt.getFocus().getBytes()), cnt.getCntType());

		// if the src has a url, we try to use the java code
		if ((canDoNative == null && src.hasChild("url", false)) || (canDoNative != null && canDoNative)) {
			try {
				if (VersionUtilities.isR2Ver(version)) {
					return org.hl7.fhir.validation.VersionConvertor.convertVersionNativeR2(context, targetVer, cnt, format);
				} else if (VersionUtilities.isR2BVer(version)) {
					return org.hl7.fhir.validation.VersionConvertor.convertVersionNativeR2b(context, targetVer, cnt, format);
				} else if (VersionUtilities.isR3Ver(version)) {
					return org.hl7.fhir.validation.VersionConvertor.convertVersionNativeR3(context, targetVer, cnt, format);
				} else if (VersionUtilities.isR4Ver(version)) {
					return org.hl7.fhir.validation.VersionConvertor.convertVersionNativeR4(context, targetVer, cnt, format);
				} else if (VersionUtilities.isR4BVer(version)) {
					return org.hl7.fhir.validation.VersionConvertor.convertVersionNativeR4b(context, targetVer, cnt, format);
				} else if (VersionUtilities.isR5Ver(version)) {
					return org.hl7.fhir.validation.VersionConvertor.convertVersionNativeR5(context, targetVer, cnt, format);
				} else {
					throw new FHIRException("Source version not supported yet: " + version);
				}
			} catch (final Exception e) {
				log.error("Conversion failed using Java convertor: " + e.getMessage());
			}
		}
		// ok, we try converting using the structure maps
		log.info("Loading hl7.fhir.xver.r4");
		this.getIgLoader().loadIg(this.getIgs(), this.getBinaries(), "hl7.fhir.xver.r4", false);
		final String url = getVersionMapId(version, src.fhirType(), targetVer);
		final org.hl7.fhir.services.elementmodel.Element resource = this.prepareCoreTransform(url).run(src);
		final ByteArrayOutputStream bs = new ByteArrayOutputStream();
		Manager.compose(context, resource, bs, format, OutputStyle.PRETTY, null);
		return bs.toByteArray();
	}

	/**
	 * The URL of the StructureMap that converts a resource type between two FHIR versions, a copy of the private
	 * {@code ValidationEngine.getMapId} of org.hl7.fhir.core 7.0.11.
	 */
	private static String getVersionMapId(final String version, final String type, final String targetVer) {
		if (VersionUtilities.isR2Ver(version)) {
			if (VersionUtilities.isR3Ver(targetVer)) {
				return "http://hl7.org/fhir/StructureMap/" + type + "2to3";
			}
		} else if (VersionUtilities.isR3Ver(version)) {
			if (VersionUtilities.isR2Ver(targetVer)) {
				return "http://hl7.org/fhir/StructureMap/" + type + "3to2";
			} else if (VersionUtilities.isR4Ver(targetVer)) {
				return "http://hl7.org/fhir/StructureMap/" + type + "3to4";
			}
		} else if (VersionUtilities.isR4Ver(version)) {
			if (VersionUtilities.isR3Ver(targetVer)) {
				return "http://hl7.org/fhir/StructureMap/" + type + "4to3";
			} else if (VersionUtilities.isR5Ver(targetVer)) {
				return "http://hl7.org/fhir/StructureMap/" + type + "4to5";
			}
		} else if (VersionUtilities.isR5Ver(version)) {
			if (VersionUtilities.isR4Ver(targetVer)) {
				return "http://hl7.org/fhir/StructureMap/" + type + "5to4";
			}
		}
		throw new FHIRException("Source/Target version not supported: " + version + " -> " + targetVer);
	}

	/**
	 * returns the explication FHIR version of it the FHIR resource contains the version inside the url
	 * http://hl7.org/fhir/3.0/StructureDefinition/Account
	 * @param url
	 * @return
	 */
	private @Nullable String getFhirVersion(@Nullable String url) {
		return VersionUtilities.getMajMin(url);
	}

	/**
	 * gets the canonical for either source or target, we assume currently that the fhir source or target is the default canonical for the source and target, this might not be true
	 * however this approach is used in the getTargetResourceFromStructureMap below
	 * @param map
	 * @param mode
	 * @return
	 */
	private @Nullable String getCanonicalFromStructureMap(StructureMap map, StructureMap.StructureMapModelModeVS mode) {
		String targetTypeUrl = null;
		for (StructureMap.StructureMapStructureComponent component : map.getStructureList()) {
			if (component.getMode() == mode) {
				targetTypeUrl = component.getUrl();
				break;
			}
		}

		return targetTypeUrl;
	}

	private org.hl7.fhir.services.elementmodel.Element getTargetResourceFromStructureMap(StructureMap map, @Nullable SimpleWorkerContext targetContext) {
		String targetTypeUrl = null;
		SimpleWorkerContext context = (targetContext!=null ? targetContext : this.getContext());
		for (StructureMap.StructureMapStructureComponent component : map.getStructureList()) {
			if (component.getMode() == StructureMap.StructureMapModelModeVS.TARGET) {
				targetTypeUrl = component.getUrl();
				break;
			}
		}

		if (targetTypeUrl == null) {
			log.error("Unable to determine resource URL for target type");
			throw new FHIRException("Unable to determine resource URL for target type");
		}

		// We remove the FHIR version from the FHIR Core canonical if necessary
		// E.g. http://hl7.org/fhir/3.0/StructureDefinition/CodeSystem
		if (Utilities.isAbsoluteUrl(targetTypeUrl)) {
			int index = targetTypeUrl.indexOf("/"+context.getFHIRVersion().substring(0,3)+"/");
			if (index >= 0) {
				targetTypeUrl = targetTypeUrl.substring(0, index)+targetTypeUrl.substring(index+4);
			}
		}

		// Extract the StructureDefinition version from the targetTypeUrl if it is present
		// E.g. http://hl7.org/fhir/StructureDefinition/CodeSystem|4.0.1
		String targetVersion = null;
		final int versionPipeIndex = targetTypeUrl.indexOf('|');
		if (versionPipeIndex > 0) {
			targetVersion = targetTypeUrl.substring(versionPipeIndex + 1);
			targetTypeUrl = targetTypeUrl.substring(0, versionPipeIndex);
		}

		// Let's find that StructureDefinition in our context
		StructureDefinition structureDefinition = null;
		for (StructureDefinition sd : context.fetchResourcesByType(StructureDefinition.class)) {
			if (sd.getUrl().equalsIgnoreCase(targetTypeUrl)) {
				if (targetVersion == null || targetVersion.equals(sd.getVersion())) {
					structureDefinition = sd;
					break;
				}
			}
		}

		if (structureDefinition == null) {
			final var message = "Unable to find StructureDefinition for canonical URL '%s' and version '%s' in the context".formatted(targetTypeUrl, targetVersion);
			log.error(message);
			throw new FHIRException(message);
		}

		return Manager.build(context, structureDefinition);
	}

	/**
	 * adds a canonical resource to the loaded packages, please note that it will
	 * replace a resource with the same canonical url
	 *
	 * @param stream canonical resource to add
	 * @throws FHIRException FHIR Exception
	 */
	public void addCanonicalResource(InputStream stream) throws FHIRException {
		getContext().loadFromFile(stream, "", null);
	}

	/**
	 * adds a canonical resource to the loaded packages, please note that it will
	 * replace a resource with the same canonical url for FHIR R4
	 *
	 * @param resource canonical resource to add
	 * @throws FHIRException FHIR Exception
	 */
	public void addCanonicalResource(Resource resource) throws FHIRException {
		org.hl7.fhir.model.core.Resource r5 = VersionConvertorFactory_40_N.convertResource(resource);
		getContext().cacheResource(r5);
	}

	/**
	 * adds a canonical resource to the loaded packages, please note that it will
	 * replace a resource with the same canonical url for FHIR R4B
	 *
	 * @param resource canonical resource to add
	 * @throws FHIRException FHIR Exception
	 */
	public void addCanonicalResource(org.hl7.fhir.r4b.model.CanonicalResource resource) throws FHIRException {
		org.hl7.fhir.model.core.Resource r5 = VersionConvertorFactory_43_N.convertResource(resource);
		getContext().cacheResource(r5);
	}

	/**
	 * adds a canonical resource to the loaded packages, please note that it will
	 * replace a resource with the same canonical url  for FHIR R5
	 *
	 * @param resource canonical resource to add
	 * @throws FHIRException FHIR Exception
	 */
	public void addCanonicalResource(org.hl7.fhir.model.core.CanonicalResource resource) throws FHIRException {
		getContext().cacheResource(resource);
	}

	/**
	 * adds a canonical resource to the loaded packages, please note that it will
	 * replace a resource with the same canonical url  for FHIR R5 (HAPI R5 model)
	 *
	 * @param resource canonical resource to add
	 * @throws FHIRException FHIR Exception
	 */
	public void addCanonicalResource(org.hl7.fhir.r5.model.CanonicalResource resource) throws FHIRException {
		getContext().cacheResource(R6Model.fromR5(resource));
	}

	/**
	 * Validates a FHIR resource and provides an OperationOutcome as output
	 *
	 * @param stream     resource to validate as input stream
	 * @param format     format of resource
	 * @param profileUrl profile to validate against, null to validate against the resource type only
	 * @return result as Operation Outcome
	 * @throws FHIRException     FHIR Exception, e.g. if the profile isn't found
	 * @throws IOException       IO Exception
	 * @throws EOperationOutcome Exception OperationOutcome
	 */
	public OperationOutcome validate(final InputStream stream,
												final FhirFormat format,
												final @Nullable String profileUrl)
			throws FHIRException, IOException, EOperationOutcome {
		return this.messagesToOutcome(this.validate(format, stream, profileUrl), this.getContext());
	}

	/**
	 * Validates a FHIR resource and provides an OperationOutcome as output
	 *
	 * @param resource   FHIR R4 resource
	 * @param profileUrl profile to validate against, null to validate against the resource type only
	 * @return result as Operation Outcome
	 * @throws FHIRException     FHIR Exception, e.g. if the profile isn't found
	 * @throws IOException       IO Exception
	 * @throws EOperationOutcome Exception OperationOutcome
	 */
	public OperationOutcome validate(final Resource resource, final @Nullable String profileUrl)
			throws FHIRException, IOException, EOperationOutcome {
		final var result = new org.hl7.fhir.r4.formats.JsonParser().composeBytes(resource);
		return this.validate(new ByteArrayInputStream(result), FhirFormat.JSON, profileUrl);
	}

	/**
	 * Validates a FHIR resource and provides the validation messages as output
	 *
	 * @param format     format of resource
	 * @param stream     resource to validate as input stream
	 * @param profileUrl profile to validate against, null to validate against the resource type only
	 * @return the validation messages
	 * @throws FHIRException     FHIR Exception, e.g. if the profile isn't found
	 * @throws IOException       IO Exception
	 * @throws EOperationOutcome Exception OperationOutcome
	 */
	public List<ValidationMessage> validate(final FhirFormat format,
														 final InputStream stream,
														 final @Nullable String profileUrl)
			throws FHIRException, IOException, EOperationOutcome {
		StructureDefinition sd = null;
		String profile = "the resource type only";
		if (profileUrl != null) {
			sd = this.getStructureDefinitionR6(profileUrl);
			if (sd == null) {
				throw new FHIRException("Unable to find the profile " + profileUrl);
			}
			// hasDate(): getDateElement() would add an empty date to the profile, which is shared by the requests
			profile = sd.getVersionedUrl() + (sd.hasDate() ? " (" + sd.getDateElement().asStringValue() + ")" : "");
		}
		log.info("Validating against " + profile);
		final List<ValidationMessage> messages = new ArrayList<>();
		final InstanceValidator validator = getValidator(format);
		final ValidationFrame frame = new ValidationFrame(getValidatorSettings(), new ValidatorSession(), messages);
		validator.validate(frame, stream, format, (sd != null) ? new ArrayList<>(List.of(sd)) :  new ArrayList<>());
		log.info("Finished validation against " + profile);
		return this.filterValidationMessages(messages);
	}

	/**
	 * Get the corresponding StructureDefinition (versionless R6 model of the validator)
	 *
	 * @param profile
	 * @return
	 */
	public @Nullable StructureDefinition getStructureDefinitionR6(final String profile) {
		return this.getContext().fetchResource(StructureDefinition.class, profile, org.hl7.fhir.model.core.VersionResolutionRules.defaultRule());
	}

	/**
	 * Get the corresponding StructureDefinition (HAPI R5 model), a conversion of
	 * {@link #getStructureDefinitionR6(String)}
	 *
	 * @param profile
	 * @return
	 */
	public org.hl7.fhir.r5.model.@Nullable StructureDefinition getStructureDefinitionR5(final String profile) {
		final StructureDefinition sd = getStructureDefinitionR6(profile);
		return sd == null ? null : (org.hl7.fhir.r5.model.StructureDefinition) R6Model.toR5(sd);
	}

    /**
	 * Returns a canonical resource defined by its url
	 *
	 * @param canonical
	 * @param fhirVersion
	 * @return
	 */
	public @Nullable IBaseResource getCanonicalResource(String canonical, String fhirVersion) {
		org.hl7.fhir.model.core.Resource fetched = this.getContext().fetchResource(null, canonical, org.hl7.fhir.model.core.VersionResolutionRules.defaultRule());
		// allResourcesById is not package aware (???) so we need to fetch it again
		if (fetched!=null) {
			org.hl7.fhir.model.core.Resource fetched2  = this.getContext().fetchResource(fetched.getClass(), canonical, org.hl7.fhir.model.core.VersionResolutionRules.defaultRule());
			if (fetched2 != null) {
				switch(fhirVersion) {
					case "4.0.1":
						return VersionConvertorFactory_40_N.convertResource(fetched2);
					case "4.3.0":
						return VersionConvertorFactory_43_N.convertResource(fetched2);
					case "5.0.0":
						return VersionConvertorFactory_50_N.convertResource(fetched2);
				}
			}
		}
		return null;
	}

	// same as above but called from the validator on the meta data type
	// @Override
	// public CanonicalResource fetchCanonicalResource(IResourceValidator validator, String url) throws URISyntaxException {
	// 	return super.fetchCanonicalResource(validator, url);
		// we have an issue when just override the above, however we look not to get into here and d
		// aused by: java.lang.Error: The version 0.0 is not currently supported
        // at org.hl7.fhir.convertors.txClient.TerminologyClientFactory.makeClient(TerminologyClientFactory.java:57)
        // at org.hl7.fhir.validation.cli.services.StandAloneValidatorFetcher.fetchCanonicalResource(StandAloneValidatorFetcher.java:260)
        // at org.hl7.fhir.validation.ValidationEngine.fetchCanonicalResource(ValidationEngine.java:1051)
        // at ch.ahdis.matchbox.engine.MatchboxEngine.fetchCanonicalResource(MatchboxEngine.java:414)
        // at org.hl7.fhir.validation.instance.InstanceValidator.lookupProfileReference(InstanceValidator.java:4861)
        // at org.hl7.fhir.validation.instance.InstanceValidator.start(InstanceValidator.java:4782)
        // at org.hl7.fhir.validation.instance.InstanceValidator.validateResource(InstanceValidator.java:6184)
        // at org.hl7.fhir.validation.instance.InstanceValidator.validate(InstanceValidator.java:879)
        // at org.hl7.fhir.validation.instance.InstanceValidator.validate(InstanceValidator.java:713)
        // at ch.ahdis.matchbox.engine.MatchboxEngine.validate(MatchboxEngine.java:344)
	// }

	@Override
	public boolean fetchesCanonicalResource(IResourceValidator validator, String url) {
		// don't use the fetcher, should we do this better in directly in StandAloneValidatorFetcher implmentation
		// https://github.com/ahdis/matchbox/issues/67
		return getCanonicalResource(url,"5.0.0") != null;
	}

	/**
	 * Returns a canonical resource defined by its type and uri
	 *
	 * @param type resource type
	 * @param id   resource id
	 * @return
	 */
	public @Nullable IBaseResource getCanonicalResourceById(final String type, final String id) {
		org.hl7.fhir.model.core.Resource fetched = this.getContext().fetchResourceById(type, id);
		if (fetched != null) {
			if ("5.0.0".equals(this.getVersion())) {
				return VersionConvertorFactory_50_N.convertResource(fetched);
			}
			if ("4.3.0".equals(this.getVersion())) {
				return VersionConvertorFactory_43_N.convertResource(fetched);
			}
			return VersionConvertorFactory_40_N.convertResource(fetched);
		}
		return null;
	}

    /**
	 * Parses a FHIR Structure Map from the textual representation according to the
	 * FHIR Mapping Language grammar (see
	 * http://build.fhir.org/mapping-language.html#grammar), in the versionless R6 model of the validator
	 *
	 * @param content FHIR Mapping Language text
	 * @return parsed StructureMap resource
	 * @throws FHIRException FHIR Exception
	 */
	public StructureMap parseMapR6(String content) throws IOException, FHIRException {
		List<Base> outputs = new ArrayList<>();
		StructureMapTools scu = new MatchboxStructureMapUtilities(fmlParseContext,
				new TransformSupportServices(fmlParseContext, outputs), this);
		StructureMap map = scu.parse(content, "map");
		map.getText().setStatus(NarrativeStatus.GENERATED);
		map.getText().setDiv(new XhtmlNode(NodeType.Element, "div"));
		String render = StructureMapTools.render(map);
		map.getText().getDiv().addTag("pre").addText(render);
		return map;
	}

	/**
	 * Parses a FHIR Structure Map from the textual representation according to the
	 * FHIR Mapping Language grammar (see
	 * http://build.fhir.org/mapping-language.html#grammar), in the HAPI R5 model
	 *
	 * @param content FHIR Mapping Language text
	 * @return parsed StructureMap resource
	 * @throws FHIRException FHIR Exception
	 */
	public org.hl7.fhir.r5.model.StructureMap parseMapR5(String content) throws IOException, FHIRException {
		return (org.hl7.fhir.r5.model.StructureMap) R6Model.toR5(parseMapR6(content));
	}


	/**
	 * Parses a FHIR Structure Map from the textual representation according to the
	 * FHIR Mapping Language grammar (see
	 * http://build.fhir.org/mapping-language.html#grammar)
	 *
	 * @param content FHIR Mapping Language text
	 * @return parsed StructureMap resource
	 * @throws IOException FHIR Exception
	 * @throws FHIRException FHIR Exception
	 */
	public org.hl7.fhir.r4.model.StructureMap parseMap(String content) throws IOException, FHIRException {
		return (org.hl7.fhir.r4.model.StructureMap) VersionConvertorFactory_40_N.convertResource(parseMapR6(content));
	}

	/**
	 * creates the snapshot for the provided StructureDefinition, in place
	 *
	 * @param sd StructureDefinition with differential
	 * @return the StructureDefinition sd with snapshot (differential applied to base
	 *         definition), null if the snapshot couldn't be generated
	 * @throws FHIRException FHIR Exception
	 * @throws IOException   IO Exception
	 */
	public org.hl7.fhir.r4.model.@Nullable StructureDefinition createSnapshot(org.hl7.fhir.r4.model.StructureDefinition sd)
			throws FHIRException, IOException {
		final StructureDefinition snapshot = createSnapshot((StructureDefinition) VersionConvertorFactory_40_N.convertResource(sd));
		if (snapshot == null) {
			return null;
		}
		((org.hl7.fhir.r4.model.StructureDefinition) VersionConvertorFactory_40_N.convertResource(snapshot)).copyValues(sd);
		return sd;
	}

	/**
	 * creates the snapshot for the provided StructureDefinition, in place
	 *
	 * @param sd StructureDefinition with differential
	 * @return the StructureDefinition sd with snapshot (differential applied to base
	 *         definition), null if the snapshot couldn't be generated
	 * @throws FHIRException FHIR Exception
	 * @throws IOException   IO Exception
	 */
	public @Nullable StructureDefinition createSnapshot(StructureDefinition sd)
			throws FHIRException, IOException {
		try {
			new ContextUtilities(this.getContext()).generateSnapshot(sd);
		  } catch (Exception e) {
			// not sure what to do in this case?
			log.error("Unable to generate snapshot for "+sd.getUrl(), e);
			return null;
		  }
		return sd;
	}

	/**
	 * creates the snapshot for the provided StructureDefinition (HAPI R5 model), in place
	 *
	 * @param sd StructureDefinition with differential
	 * @return the StructureDefinition sd with snapshot (differential applied to base
	 *         definition), null if the snapshot couldn't be generated
	 * @throws FHIRException FHIR Exception
	 * @throws IOException   IO Exception
	 */
	public org.hl7.fhir.r5.model.@Nullable StructureDefinition createSnapshot(org.hl7.fhir.r5.model.StructureDefinition sd)
			throws FHIRException, IOException {
		final StructureDefinition snapshot = createSnapshot((StructureDefinition) R6Model.fromR5(sd));
		if (snapshot == null) {
			return null;
		}
		((org.hl7.fhir.r5.model.StructureDefinition) R6Model.toR5(snapshot)).copyValues(sd);
		return sd;
	}

	/**
	 * @param input      input to run fhirpath expression against
	 * @param inputJson  if input format is json or xml
	 * @param expression fhirPath expression
	 * @return result
	 * @throws FHIRException FHIR Exception
	 * @throws IOException   IO Exception
	 */
	public String evaluateFhirPath(final String input,
											 final boolean inputJson,
											 final String expression)
			throws FHIRException, IOException {
		FHIRPathEngine fpe = this.getValidator(null).getFHIRPathEngine();
		Element e = Manager.parseSingle(this.getContext(), new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
				(inputJson ? FhirFormat.JSON : FhirFormat.XML));
		// the host services of the validator (resolve(), conformsTo()) need a ValidationContext, with the input as the
		// resource and the settings of the engine
		setParentsForValidator(e, null);
		final var frame = new ValidationFrame(this.getValidatorSettings(), new ValidatorSession(), new ArrayList<>());
		final var valContext = new ValidationContext(frame, e);
		return fpe.evaluateToString(valContext, e, e, e, fpe.parse(expression));
	}

	/**
	 * Sets the parents the validator navigates, as the private {@code InstanceValidator.setParents} does before it
	 * validates: a {@code ValidationContext} requires them on its root, {@code resolve()} uses them to find the resource
	 * that contains a {@code #id} reference, and the validation of {@code conformsTo()} uses them.
	 */
	private static void setParentsForValidator(final Element element, final @Nullable Element parent) {
		element.setParentForValidator(parent);
		for (final Element child : element.getChildList()) {
			setParentsForValidator(child, element);
		}
	}


	public String convert(final String input, final boolean inputJson ) throws FHIRException, IOException {
	    Element e = Manager.parseSingle(this.getContext(), new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
	            (inputJson ? FhirFormat.JSON : FhirFormat.XML));
	    ByteArrayOutputStream bs = new ByteArrayOutputStream();
	    Manager.compose(this.getContext(), e, bs, (inputJson ? FhirFormat.XML : FhirFormat.JSON), OutputStyle.PRETTY, null);
	    String result = new String(bs.toByteArray());
	    bs.close();
	    return result;
    }

	/**
	 * Loads an IG in the engine from its NPM package as an {@link InputStream}, its ID and version. The
	 * {@link InputStream} will be closed by {@link org.hl7.fhir.utilities.npm.NpmPackage#readStream}.
	 * <p>
	 * The package dependencies shall be added manually, no recursive loading will be performed.
	 *
	 * @param inputStream The NPM package input stream. It will be closed.
	 */
	public void loadPackage(final InputStream inputStream) throws IOException {
		final NpmPackage npmPackage = NpmPackage.fromPackage(Objects.requireNonNull(inputStream));

		// Remove the dependencies to disable recursive loading
		npmPackage.getNpm().set("dependencies", new JsonObject());
		if (npmPackage.isCoreExamples()) {
			return;
		}
		// Like IgLoader.loadPackage(npmPackage, true), but the terminology resources are loaded lazily
		final IContextResourceLoaderN loader = loaderForVersion(npmPackage.fhirVersion());
		if (loader == null) {
			throw new FHIRException("Unable to initiate the context loader because the FHIR version is unknown: " + npmPackage.fhirVersion());
		}
		this.getContext().loadFromPackage(npmPackage, LazyTerminologyLoader.withoutLazyLoadedTypes(loader));
		LazyTerminologyLoader.registerProxies(this.getContext(), npmPackage, new PackageInformation(npmPackage, false),
														  loader, null);
	}

	/**
	 * Copies the given list, removes messages if they are warning and match a list of ignored messages.
	 *
	 * @param messages The original list of validation messages.
	 * @return A copy of the message list, without issues that have to be filtered.
	 */
	public List<ValidationMessage> filterValidationMessages(final List<ValidationMessage> messages) {
		final List<Pattern> ignoredPatterns = this.compileSuppressedWarnInfoPatterns();
		return messages.stream()
			.filter(message -> {
				if (message.getLevel() != ValidationMessage.IssueSeverity.WARNING && message.getLevel() != ValidationMessage.IssueSeverity.INFORMATION) {
					// We keep everything that is not a warning or an information
					return true;
				}
				// We keep the warning only if it matches no
				return ignoredPatterns.stream().noneMatch(pattern -> pattern.matcher(message.getMessage()).find());
			})
			.collect(Collectors.toList());
	}

	/**
	 * Filters the given list of slices messages by removing those that match the suppressed warning/information patterns.
	 *
	 * @param htmlMessage The htmlMEssage to filter.
	 * @return The filtered list of messages.
	 */
	public List<String> filterSlicingMessages(final @Nullable String htmlMessage) {
		List<String> liElements = new ArrayList<>();
		if (htmlMessage == null) {
			return liElements;
		}
		String[] uls = htmlMessage.split("<ul>");
		// Parent:        This element does not match any known slice defined in the profile http://hl7.org/fhir/uv/ips/StructureDefinition/Bundle-uv-ips|2.0.0-ballot (this may not be a problem, but you should check that it's not intended to match a slice)
		// First Message: This element does not match any known slice Defined in the profile http://hl7.org/fhir/uv/ips/StructureDefinition/Bundle-uv-ips|2.0.0-ballot (this may not be a problem, but you should check that it's not intended to match a slice)
		for (int ul=1; ul<uls.length; ++ul) { // we ignore the first because it as repetition of the origin message
			String[] lis = uls[ul].split("<li>");
			for (String li: lis) {
				if (li.length()>0) {
					String linoclose = li.replaceAll("</li>", "");
					String ulnoclose = linoclose.replaceAll("</ul>", "");
					if (ulnoclose.trim().length()>0) {
						liElements.add(ulnoclose);
					}
				}
			}
		}
		final List<Pattern> ignoredPatterns = this.compileSuppressedWarnInfoPatterns();
		return liElements.stream()
			.filter(message -> {
				return ignoredPatterns.stream().noneMatch(pattern -> pattern.matcher(message).find());
			})
			.collect(Collectors.toList());
	}


	/**
	 * Adds a text to the list of suppressed validation warning/information-level issues.
	 * <p>
	 * Implementation note: The text is Regex-escaped before being added to the list.
	 *
	 * @param messageId The messageId to check.
	 * @param regexPath The regexPath to check.
	 */
	public void addSuppressedError(final String messageId, final String regexPath) {
		final var advisor = getMatchboxValidationPolicyAdvisor();
		if (advisor != null) {
			advisor.addSuppressedError(messageId, regexPath);
		} else {
			log.error("ValidationPolicyAdvisor not found to add suppressed error for messageId: " + messageId + " and regexPath: " + regexPath);
		}
	}

	/**
	 * Adds a text to the set of suppressed validation warning/information-level issues.
	 * <p>
	 * Implementation note: The text is Regex-escaped before being added to the set.
	 *
	 * @param text The text to add.
	 */
	public void addSuppressedWarnInfo(final String text) {
		this.suppressedWarnInfoPatterns.add(Pattern.quote(Objects.requireNonNull(text)));
	}

	/**
	 * Adds a Regex pattern to the set of suppressed validation warning/information-level issues.
	 *
	 * @param pattern The Regex pattern to add.
	 */
	public void addSuppressedWarnInfoPattern(final String pattern) {
		this.suppressedWarnInfoPatterns.add(Objects.requireNonNull(pattern));
	}

	/**
	 * Returns the set of suppressed validation warning/information-level issues.
	 */
	public Set<String> getSuppressedWarnInfoPatterns() {
		return this.suppressedWarnInfoPatterns;
	}

	/**
	 * Returns the set of suppressed validation error issues.
	 */
	public Set<String> getSuppressedErrors() {
		final var advisor = getMatchboxValidationPolicyAdvisor();
		if (advisor != null) {
			return advisor.getSuppressedErrorMessages();
		}
		return Collections.emptySet();
	}

	/**
	 * The settings for one validation: those of the parameters, and the extensions the engine allows
	 * ({@link #isAnyExtensionsAllowed()}, {@link #getExtensionDomains()}) in addition to those the parameters allow.
	 * Since org.hl7.fhir.core 7.0.11 a validator from {@link #getValidator(FhirFormat)} has no settings of its own,
	 * they're passed to each validation in a {@link ValidationFrame}.
	 */
	@Override
	public ValidatorSettings getValidatorSettings(final InstanceValidatorParameters instanceValidatorParameters) throws IOException {
		final ValidatorSettings settings = super.getValidatorSettings(instanceValidatorParameters);
		if (this.isAnyExtensionsAllowed()) {
			settings.setAnyExtensionsAllowed(true);
		}
		if (this.getExtensionDomains() != null) {
			for (final String domain : this.getExtensionDomains()) {
				if (!settings.getExtensionDomains().contains(domain)) {
					settings.getExtensionDomains().add(domain);
				}
			}
		}
		return settings;
	}

	/**
	 * Returns the number of resources that {@link #fetch} keeps converted to the element model.
	 */
	public int getFetchCacheSize() {
		return this.getFetchCacheUrls().size();
	}

	/**
	 * Returns the most rules a transform can run, 0 or less for no limit.
	 */
	public long getTransformMaxRules() {
		return this.transformMaxRules;
	}

	/**
	 * Sets the most rules a transform can run (default {@value #DEFAULT_TRANSFORM_MAX_RULES}). Each rule a transform
	 * runs counts, for each item its source finds, so a large input needs a higher limit. The limit stops a map whose
	 * groups call each other recursively, which can grow exponentially and run out of memory before it runs out of
	 * time.
	 * <p>
	 * The limits apply to all transforms of the engine, also to those of the CLI ({@code transform(String, String)})
	 * and to the conversion between FHIR versions with StructureMaps ({@code transformVersion}).
	 *
	 * @param transformMaxRules the most rules, 0 or less for no limit
	 */
	public void setTransformMaxRules(final long transformMaxRules) {
		this.transformMaxRules = transformMaxRules;
	}

	/**
	 * Returns the longest a transform can take (ms), 0 or less for no limit.
	 */
	public long getTransformMaxExecutionMillis() {
		return this.transformMaxExecutionMillis;
	}

	/**
	 * Sets the longest a transform can take, including the FHIRPath it runs (default
	 * {@value #DEFAULT_TRANSFORM_MAX_EXECUTION_MILLIS} ms), to all transforms of the engine as the rule limit
	 * ({@link #setTransformMaxRules(long)}).
	 *
	 * @param transformMaxExecutionMillis the longest a transform can take (ms), 0 or less for no limit
	 */
	public void setTransformMaxExecutionMillis(final long transformMaxExecutionMillis) {
		this.transformMaxExecutionMillis = transformMaxExecutionMillis;
	}

	/**
	 * Compiles the list of suppressed validation warning/information-level issues into a list of {@link Pattern}.
	 * The compiled patterns are kept until the set of patterns changes.
	 */
	protected List<Pattern> compileSuppressedWarnInfoPatterns() {
		final var compiled = this.compiledSuppressedWarnInfoPatterns;
		if (compiled.source().equals(this.suppressedWarnInfoPatterns)) {
			return compiled.patterns();
		}
		final Set<String> source = Set.copyOf(this.suppressedWarnInfoPatterns);
		final List<Pattern> patterns = source.stream().map(Pattern::compile).toList();
		this.compiledSuppressedWarnInfoPatterns = new CompiledPatterns(source, patterns);
		return patterns;
	}

	public @Nullable ValidationPolicyAdvisor getMatchboxValidationPolicyAdvisor() {
		IValidationPolicyAdvisor advisor = getPolicyAdvisor();
		while (advisor != null && !(advisor instanceof ValidationPolicyAdvisor)) {
			advisor = advisor.getPolicyAdvisor();
		}
		if (advisor != null) {
			return (ValidationPolicyAdvisor) advisor;
		}
		return null;
	}

	/**
	 * Maps a list of {@link ValidationMessage} to an R4 {@link OperationOutcome}.
	 */
	protected OperationOutcome messagesToOutcome(final List<ValidationMessage> messages,
																final SimpleWorkerContext context)
		throws IOException, FHIRException, EOperationOutcome {
		final var op = new org.hl7.fhir.model.core.OperationOutcome();
		messages.stream().map(vm -> OperationOutcomeUtilities.convertToIssue(vm, op))
			.forEach(op.getIssueList()::add);
		final var rc = new RenderingContext(context, null, null, null, "http://hl7.org/fhir", "", null,
											 RenderingContext.ResourceRendererMode.END_USER, RenderingContext.GenerationRules.VALID_RESOURCE);
 		new RendererFactory().factory(op, rc).renderResource(ResourceWrapper.forResource(rc.getContextUtilities(), op));
		return (OperationOutcome) (VersionConvertorFactory_40_N.convertResource(op));
	}

	public enum FilesystemPackageCacheMode {
		USER, SYSTEM, TESTING, CUSTOM
	}


	/**
	 * Stores the terminology cache in a folder: the cached results are read from it, and the new ones written to it.
	 * Without it, the terminology cache of the context is in memory only.
	 *
	 * @param cacheDir the folder of the terminology cache
	 * @throws FileNotFoundException
	 * @throws FHIRException
	 * @throws IOException
	 */
	public void useTxCacheFolder(final String cacheDir) throws FileNotFoundException, FHIRException, IOException {
		getContext().initTxCache(Objects.requireNonNull(cacheDir));
		getContext().setCachingAllowed(true);
	}

	/**
	 * Disables the terminology cache: the results of the terminology server aren't cached, neither in memory nor in a
	 * folder.
	 */
	public void disableTxCache() {
		getContext().setCachingAllowed(false);
	}

	/**
	 * Stores the terminology cache in a folder, or disables it if the folder is null.
	 *
	 * @param cacheDir the folder of the terminology cache, null to disable it
	 * @deprecated use {@link #useTxCacheFolder(String)} or {@link #disableTxCache()}
	 */
	@Deprecated
	public void initTxCache(@Nullable String cacheDir) throws FileNotFoundException, FHIRException, IOException {
		if (cacheDir != null) {
			useTxCacheFolder(cacheDir);
		} else {
			disableTxCache();
		}
	}

}
