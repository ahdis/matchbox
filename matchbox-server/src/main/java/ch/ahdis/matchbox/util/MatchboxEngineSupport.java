package ch.ahdis.matchbox.util;

import ch.ahdis.matchbox.packages.SharedPackageResourcesCache;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.locks.ReentrantReadWriteLock;

import ch.ahdis.matchbox.CliContext;
import ch.ahdis.matchbox.EngineLoggingService;
import ch.ahdis.matchbox.config.property.MatchboxFhirProperties;
import ch.ahdis.matchbox.engine.exception.IgLoadException;
import ch.ahdis.matchbox.engine.exception.MatchboxEngineCreationException;
import ch.ahdis.matchbox.engine.exception.MatchboxUnsupportedFhirVersionException;
import ch.ahdis.matchbox.engine.exception.TerminologyServerException;

import ch.ahdis.matchbox.packages.IgLoaderFromJpaPackageCache;
import ch.ahdis.matchbox.util.http.HttpRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.codec.digest.DigestUtils;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.services.conformance.R5ExtensionsLoader;
import org.hl7.fhir.standalone.terminology.client.TerminologyClientContext;
import org.hl7.fhir.services.validation.constants.ReferenceValidationPolicy;
import org.hl7.fhir.utilities.FhirPublication;
import org.hl7.fhir.validation.service.DisabledValidationPolicyAdvisor;
import org.hl7.fhir.validation.service.StandAloneValidatorFetcher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.jpa.api.dao.DaoRegistry;
import ca.uhn.fhir.jpa.binary.api.IBinaryStorageSvc;
import ca.uhn.fhir.jpa.dao.data.INpmPackageVersionDao;
import ca.uhn.fhir.jpa.dao.data.INpmPackageVersionResourceDao;
import ca.uhn.fhir.jpa.model.entity.NpmPackageVersionEntity;
import ca.uhn.fhir.jpa.model.entity.NpmPackageVersionResourceEntity;
import ca.uhn.fhir.jpa.packages.IHapiPackageCacheManager;
import ca.uhn.fhir.jpa.packages.JpaPackageCache;
import ch.ahdis.matchbox.engine.MatchboxEngine;
import ch.ahdis.matchbox.engine.MatchboxEngine.MatchboxEngineBuilder;
import ch.ahdis.matchbox.engine.ValidationPolicyAdvisor;

public class MatchboxEngineSupport {

	protected static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MatchboxEngineSupport.class);

	/**
	 * Set and reset under the write lock of {@link #enginesLock}, read without it to choose the lock, hence volatile.
	 */
	private volatile MatchboxEngine mainEngine = null;
	private final MatchboxEngineCache engineCache;

	/**
	 * The requests that get or create an engine hold the read lock, so that they don't wait for each other (#616). The
	 * write lock is held to (re)create the main engine, to evict the engines of an uninstalled package, and in the
	 * 'onlyOneEngine' mode, where the IGs are loaded into the main engine per request.
	 */
	private final ReentrantReadWriteLock enginesLock = new ReentrantReadWriteLock();

	/**
	 * The engines that are being created, by session id: the requests for an engine that is being created wait for
	 * it, the requests for other engines don't.
	 */
	private final Map<String, CompletableFuture<MatchboxEngine>> enginesInCreation = new ConcurrentHashMap<>();

	/**
	 * The IG of the canonicals that aren't in the main engine, by FHIR version and canonical (empty if no installed
	 * package has the canonical), so that the IG of a profile is looked up in the database only once (#616). Replaced
	 * by an empty map when packages are installed or uninstalled.
	 */
	private volatile Map<String, Optional<IgOfCanonical>> igsOfCanonicals = new ConcurrentHashMap<>();

	private record IgOfCanonical(String ig, String fhirVersion) {
	}

	/**
	 * The FHIR version of the installed packages of IGs that an engine can be created for, by the IG as
	 * {@code id#version} (stripped, {@code latest} without a version), so that it is looked up in the database only
	 * once. Only these are cached, the IGs come from requests. Replaced by an empty map when packages are installed or
	 * uninstalled.
	 */
	private volatile Map<String, String> fhirVersionsOfIgs = new ConcurrentHashMap<>();

	/**
	 * Creates an engine with the FHIR core package, by the FHIR versions that an engine can be created for.
	 */
	private static final Map<String, Callable<MatchboxEngine>> BASE_ENGINES = Map.of(
		"4.0.1", () -> new MatchboxEngineBuilder().getEngineR4(),
		"4.3.0", () -> new MatchboxEngineBuilder().getEngineR4B(),
		"5.0.0", () -> new MatchboxEngineBuilder().getEngineR5());

	/**
	 * The resources of the packages that are loaded in the engines, shared between the engines as long as one of them
	 * is alive.
	 */
	private final SharedPackageResourcesCache sharedPackageResources = new SharedPackageResourcesCache();

	/**
	 * Set by the IG loading on the startup thread and polled by request threads in {@link #getMatchboxEngine}, hence
	 * volatile.
	 */
	private volatile boolean initialized = false;

	@Autowired
	private DaoRegistry myDaoRegistry;

	@Autowired
	private INpmPackageVersionResourceDao myPackageVersionResourceDao;

	@Autowired
	private PlatformTransactionManager myTxManager;

	@Autowired
	private IHapiPackageCacheManager myPackageCacheManager;

	@Autowired
	private INpmPackageVersionDao myNpmPackageVersionDao;

	@Autowired(required = false)
	private IBinaryStorageSvc myBinaryStorageSvc;

	private CliContext cliContext;

	private final MatchboxFhirProperties matchboxFhirProperties;

	private final FhirVersionEnum serverFhirVersion;

	public MatchboxEngineSupport(final MatchboxFhirProperties matchboxFhirProperties,
										  final CliContext cliContext,
										  @Value("${hapi.fhir.fhir_version}") final FhirVersionEnum serverFhirVersion,
										  final MatchboxEngineCache engineCache) {
		this.engineCache = Objects.requireNonNull(engineCache);
		this.matchboxFhirProperties = Objects.requireNonNull(matchboxFhirProperties);
		this.serverFhirVersion = serverFhirVersion;
		this.cliContext = cliContext;
		this.cliContext.setFhirVersion(this.serverFhirVersion.getFhirVersionString());
	}

	public CliContext getClientContext() {
		return this.cliContext;
	}

	public FhirVersionEnum getServerFhirVersion() {
		return this.serverFhirVersion;
	}

	public HttpRequestWrapper createWrapper(final HttpServletRequest request,
														 final HttpServletResponse response) throws IOException {
		return new HttpRequestWrapper(request, response, this.serverFhirVersion);
	}

	public NpmPackageVersionResourceEntity loadPackageAssetByUrl(String theCanonicalUrl) {
		NpmPackageVersionResourceEntity resourceEntity  = new TransactionTemplate(myTxManager).execute(tx -> {
			String canonicalUrl = theCanonicalUrl;
			int versionSeparator = canonicalUrl.lastIndexOf('|');
			Slice<NpmPackageVersionResourceEntity> slice;
			if (versionSeparator != -1) {
				String canonicalVersion = canonicalUrl.substring(versionSeparator + 1);
				canonicalUrl = canonicalUrl.substring(0, versionSeparator);
				slice = myPackageVersionResourceDao.findByCanonicalUrlByCanonicalVersion(PageRequest.of(0, 2), canonicalUrl, canonicalVersion);
			} else {
				slice = myPackageVersionResourceDao.findCurrentVersionByCanonicalUrl(PageRequest.of(0, 2), canonicalUrl);
			}
			if (slice.isEmpty()) {
				return null;
			}
			if (slice.getContent().size()>1) {
				log.error("multiple entries with same canonical (version) for "+theCanonicalUrl);
			}
			return slice.getContent().get(0);
		});
		return resourceEntity;
	}

	public NpmPackageVersionResourceEntity loadPackageAssetByUrl(String theCanonicalUrl, FhirVersionEnum theFhirVersion) {
		NpmPackageVersionResourceEntity resourceEntity  = new TransactionTemplate(myTxManager).execute(tx -> {
			String canonicalUrl = theCanonicalUrl;
			int versionSeparator = canonicalUrl.lastIndexOf('|');
			Slice<NpmPackageVersionResourceEntity> slice;
			if (versionSeparator != -1) {
				String canonicalVersion = canonicalUrl.substring(versionSeparator + 1);
				canonicalUrl = canonicalUrl.substring(0, versionSeparator);
				slice = myPackageVersionResourceDao.findByCanonicalUrlByCanonicalVersion(PageRequest.of(0, 2), theFhirVersion, canonicalUrl, canonicalVersion);
			} else {
				slice = myPackageVersionResourceDao.findCurrentVersionByCanonicalUrl(PageRequest.of(0, 2), theFhirVersion, canonicalUrl);
			}
			if (slice.isEmpty()) {
				return null;
			}
			if (slice.getContent().size()>1) {
				log.error("multiple entries with same canonical (version) for "+theCanonicalUrl);
			}
			return slice.getContent().get(0);
		});
		return resourceEntity;
	}

	public NpmPackageVersionResourceEntity loadPackageAssetByLikeCanonicalCurrent(String canonical, FhirVersionEnum theFhirVersion) {
		if (!canonical.contains("|")) {
			if (canonical.contains("/")) {
				// remove resource id
				canonical = canonical.substring(0, canonical.lastIndexOf("/"));
				if (canonical.contains("/")) {
						// remove resource name
					String canonicalUrlLike = canonical.substring(0, canonical.lastIndexOf("/")) +"*";
					NpmPackageVersionResourceEntity resourceEntity  = new TransactionTemplate(myTxManager).execute(tx -> {
						Slice<NpmPackageVersionResourceEntity> slice = myPackageVersionResourceDao.findCurrentVersionByLikeCanonicalUrl(PageRequest.of(0, 1), theFhirVersion, canonicalUrlLike);
						if (slice.isEmpty()) {
							return null;
						}
						return slice.getContent().get(0);
					});
					return resourceEntity;
				}
			}
		}
		return null;
	}

	/**
	 * returns a cached resource stored in the session cache
	 * @param resource
	 * @param id
	 * @return
	 */
	public IBaseResource getCachedResource(final String resource, final @Nonnull String id) {
		for (final String sessionId : this.engineCache.getSessionIds()) {
			final MatchboxEngine engine = this.engineCache.fetchEngine(sessionId);
			final IBaseResource res = engine.getCanonicalResourceById(resource, id);
			if (res != null) {
				return res;
			}
		}
		return null;
	}

	/**
	 * Sets the limits of the FML transforms ($transform) of an engine from the configuration (#731).
	 */
	private void configureTransformLimits(final @Nonnull MatchboxEngine engine) {
		engine.setTransformMaxRules(this.matchboxFhirProperties.getContext().getTransformMaxRules());
		engine.setTransformMaxExecutionMillis(this.matchboxFhirProperties.getContext().getTransformMaxExecutionMillis());
	}

	private MatchboxEngine createMatchboxEngine(final @Nonnull MatchboxEngine engine,
															  final @Nullable String ig,
															  final @Nonnull CliContext cliContext) throws MatchboxEngineCreationException {
		final String forIg = (ig != null) ? "for " + ig : "";
		log.info("Creating new validate engine {} with parameters {}", forIg, cliContext.sessionId());

		final MatchboxEngine validator;
		try { validator = new MatchboxEngine(engine); }
		catch (final Exception e) { throw new MatchboxEngineCreationException(e); }
		validator.setFetchCacheMaxSize(this.matchboxFhirProperties.getContext().getFetchCacheSize());
		this.configureTransformLimits(validator);
		validator.setIgLoader(new IgLoaderFromJpaPackageCache(validator.getPcm(),
																				validator.getContext(),
																				validator.getVersion(),
																				validator.isDebug(),
																				this.myPackageCacheManager,
																				this.myNpmPackageVersionDao,
																				this.myDaoRegistry,
																				this.myBinaryStorageSvc,
																				this.myTxManager,
																	this.sharedPackageResources));
		if (ig != null) {
			try {
				validator.getIgLoader().loadIg(validator.getIgs(), validator.getBinaries(), ig, true);
				if (cliContext.getIgs()!=null) {
					for (final String igCp : cliContext.getIgs()) {
						validator.getIgLoader().loadIg(validator.getIgs(), validator.getBinaries(), igCp, true);
					}
				}
			} catch (final Exception e){
				throw new IgLoadException(e);
			}
		}
		log.debug("Package Summary: {}", validator.getContext().loadedPackageSummary());

		// The new validation engine inherits a copy of the `suppressedWarnInfoPatterns` from the main engine, which
		// could be everything from the application.yaml (if all packages were loaded).
		// We clear them here, they'll be set again in the configureValidationEngine method. The suppressed errors are
		// in the policy advisor, which the new engine shares with the main engine until configureValidationEngine
		// replaces it: they must not be cleared here.
		validator.getSuppressedWarnInfoPatterns().clear();

		this.configureValidationEngine(validator, cliContext);
		log.debug("Finished creating new validate engine for {} with parameters {}", forIg, cliContext.sessionId());

		return validator;
	}

	/**
	 * Returns the FHIR core package for the specified FHIR version in the cliContext, or {@code null} if the FHIR
	 * version is not supported.
	 */
	public @Nullable String getFhirCorePackage(final @Nonnull CliContext cliContext) {
		if (cliContext.getFhirVersion().startsWith("4.0")) {
			return "hl7.fhir.r4.core#4.0.1";
		}
		if (cliContext.getFhirVersion().startsWith("4.3")) {
			return "hl7.fhir.r4b.core#4.3.0";
		}
		if (cliContext.getFhirVersion().startsWith("5.0")) {
			return "hl7.fhir.r5.core#5.0.0";
		}
		return null;
	}

	/**
	 * Returns a Matchbox engine for the specified canonical with cliClontext parameters. It waits for the
	 * 'initialized' flag, and for the creation of the engine if another request is creating it, but not for the
	 * creation of other engines.
	 *
	 * @param canonical  URL to validate
	 * @param cliContext cliContext parameters
	 * @param create     if true, create a new engine
	 * @param reload     if true, reload the engine
	 * @return a Matchbox engine.
	 * @throws MatchboxEngineCreationException if the engine cannot be created.
	 */
	public MatchboxEngine getMatchboxEngine(final @Nullable String canonical,
														 @Nullable CliContext cliContext,
														 final boolean create,
														 final boolean reload) throws MatchboxEngineCreationException {
		this.awaitInitialized();

		if (!reload && !this.matchboxFhirProperties.getContext().isOnlyOneEngine()) {
			this.enginesLock.readLock().lock();
			try {
				// the main engine is only created under the write lock
				if (this.mainEngine != null) {
					return this.getMatchboxEngineNotLocked(canonical, cliContext, create, false);
				}
			} finally {
				this.enginesLock.readLock().unlock();
			}
		}
		this.enginesLock.writeLock().lock();
		try {
			return this.getMatchboxEngineNotLocked(canonical, cliContext, create, reload);
		} finally {
			this.enginesLock.writeLock().unlock();
		}
	}

	/**
	 * Waits until the packages are installed and the engines are initialized (the 'initialized' flag).
	 */
	public void awaitInitialized() {
		while (!this.isInitialized()) {
			log.info("ValidationEngine is not yet initialized, waiting for initialization of packages");
			try {
				Thread.sleep(2000);
			} catch (final InterruptedException e) {
				log.error("error waiting for initialization", e);
			}
		}
	}

	/**
	 * Recreates the main engine and the engines of the preloaded IGs, and sets the 'initialized' flag. It doesn't wait
	 * for the 'initialized' flag, it's used by the IG providers once they've installed the packages (load-all).
	 *
	 * @param cliContext cliContext parameters
	 * @return the main engine.
	 * @throws MatchboxEngineCreationException if the engine cannot be created.
	 */
	public MatchboxEngine reloadEngines(final @Nullable CliContext cliContext) throws MatchboxEngineCreationException {
		this.enginesLock.writeLock().lock();
		try {
			return this.getMatchboxEngineNotLocked(null, cliContext, false, true);
		} finally {
			this.enginesLock.writeLock().unlock();
		}
	}

	/**
	 * Returns a Matchbox engine for the specified canonical with cliClontext parameters. The caller holds the read lock
	 * of {@link #enginesLock}, or the write lock to create the main engine, to reload, or in the 'onlyOneEngine' mode.
	 *
	 * @param canonical  URL to validate
	 * @param cliRequestedContext cliContext parameters
	 * @param create     if true, create a new engine
	 * @param reload     if true, reload the engine
	 * @return a Matchbox engine.
	 * @throws MatchboxEngineCreationException if the engine cannot be created.
	 */
	private MatchboxEngine getMatchboxEngineNotLocked(final @Nullable String canonical,
																	  @Nullable CliContext cliRequestedContext,
																	  final boolean create,
																	  final boolean reload) throws MatchboxEngineCreationException {

		if (reload) {
			mainEngine = null;
			this.setInitialized(false);
			this.onInstalledPackagesChanged();
		}
		if (mainEngine == null) {
			CliContext cliContextMain = new CliContext(this.cliContext);
			if (this.serverFhirVersion == FhirVersionEnum.R4) {
				log.debug("Preconfigure FHIR R4");
			    mainEngine = new MatchboxEngineBuilder().getEngineR4();
				try {
					mainEngine.setIgLoader(new IgLoaderFromJpaPackageCache(mainEngine.getPcm(),
																			mainEngine.getContext(),
																			mainEngine.getVersion(),
																			mainEngine.isDebug(),
																			this.myPackageCacheManager,
																			this.myNpmPackageVersionDao,
																			this.myDaoRegistry,
																			this.myBinaryStorageSvc,
																			this.myTxManager,
																	this.sharedPackageResources));
					log.debug("Load R5 Specials");
					final var r5e = new R5ExtensionsLoader(mainEngine.getPcm(), mainEngine.getContext());
					r5e.load();
					log.debug("Load R5 Specials done");
					r5e.loadR5SpecialTypes(List.of("ActorDefinition",
															 "Requirements",
															 "SubscriptionTopic",
															 "TestPlan"));
				} catch (final Exception e) {
					throw new IgLoadException("Failed to load R5 specials", e);
				}
				log.debug("Load R5 Specials types");
				cliContextMain.setIg(this.getFhirCorePackage(cliContextMain));
				this.configureValidationEngine(mainEngine, cliContextMain);
			} else if (this.serverFhirVersion == FhirVersionEnum.R4B) {
				log.debug("Preconfigure FHIR R4B");
			    mainEngine = new MatchboxEngineBuilder().getEngineR4B();
				mainEngine.setIgLoader(new IgLoaderFromJpaPackageCache(mainEngine.getPcm(),
				mainEngine.getContext(),
				mainEngine.getVersion(),
				mainEngine.isDebug(),
				this.myPackageCacheManager,
				this.myNpmPackageVersionDao,
				this.myDaoRegistry,
				this.myBinaryStorageSvc,
				this.myTxManager,
																	this.sharedPackageResources));
				cliContextMain.setIg(this.getFhirCorePackage(cliContextMain));
				this.configureValidationEngine(mainEngine, cliContextMain);
			} else if (this.serverFhirVersion == FhirVersionEnum.R5) {
				log.debug("Preconfigure FHIR R5");
			    mainEngine = new MatchboxEngineBuilder().getEngineR5();
				mainEngine.setIgLoader(new IgLoaderFromJpaPackageCache(mainEngine.getPcm(),
				mainEngine.getContext(),
				mainEngine.getVersion(),
				mainEngine.isDebug(),
				this.myPackageCacheManager,
				this.myNpmPackageVersionDao,
				this.myDaoRegistry,
				this.myBinaryStorageSvc,
				this.myTxManager,
																	this.sharedPackageResources));
				cliContextMain.setIg(this.getFhirCorePackage(cliContextMain));
				this.configureValidationEngine(mainEngine, cliContextMain);
			} else {
				throw new MatchboxUnsupportedFhirVersionException("getMatchboxEngineNotLocked", this.serverFhirVersion);
			}

			log.info("Cached default engine forever {} with parameters {}",
						(cliContextMain.getIg() != null ? "for " + cliContextMain.getIg() : ""),
						cliContextMain.sessionId());
			mainEngine.setFetchCacheMaxSize(this.matchboxFhirProperties.getContext().getFetchCacheSize());
			this.configureTransformLimits(mainEngine);
			this.engineCache.cachePermanentEngine(cliContextMain, mainEngine);
			this.cliContext.setIg(null); // otherwise we get for reloads the pacakge name instead a new one later  set ahdis/matchbox #144

			final var preloadedIgs = this.matchboxFhirProperties.getContext().getIgsPreloaded();
			if (preloadedIgs != null && !preloadedIgs.isEmpty()) {
				// the base engines of the other FHIR versions, created once for all the preloaded IGs
				final Map<String, Optional<MatchboxEngine>> baseEngines = new HashMap<>();
				baseEngines.put(mainEngine.getVersion(), Optional.of(mainEngine));
				for (final String ig : preloadedIgs) {
					if (this.matchboxFhirProperties.getContext().isOnlyOneEngine()) {
						try {
							mainEngine.getIgLoader().loadIg(mainEngine.getIgs(), mainEngine.getBinaries(), ig, true);
						} catch (final Exception e) {
							log.error("Error generating matchbox engine due to igLoader", e);
						}
					} else {
						final var cliContextCp = new CliContext(cliContextMain);
						cliContextCp.setIg(ig); // set the ig in the cliContext that hashCode will be
						// the engine for the FHIR version of the IG, as for a request with the ig parameter
						this.findFhirVersionOfIg(ig).ifPresent(cliContextCp::setFhirVersion);
						if (this.engineCache.fetchEngine(cliContextCp) == null) {
							final MatchboxEngine baseEngine = baseEngines.computeIfAbsent(
								cliContextCp.getFhirVersion(), version -> Optional.ofNullable(this.baseEngineFor(cliContextCp)))
								.orElse(null);
							if (baseEngine == null) {
								log.error("No engine preloaded for {}: the base engine for FHIR version {} could not be created",
											 ig, cliContextCp.getFhirVersion());
								continue;
							}
							final MatchboxEngine created = this.createMatchboxEngine(baseEngine, ig, cliContextCp);
							this.engineCache.cachePermanentEngine(cliContextCp, created);
							log.info("Cached validate engine forever {} with parameters {}",
										(ig != null ? "for " + ig : ""),
										cliContextCp.sessionId());
						}
					}
				}
			}

			if (this.matchboxFhirProperties.getContext().isOnlyOneEngine()) {
				log.warn(
					"Only one engine will be provided with the preloaded ig's mentioned in application.yaml, cannot handle multiple versions of ig's, DEVELOPMENT ONLY MODE");
			}
		}

		if (cliRequestedContext == null || cliRequestedContext == this.cliContext) {
			cliRequestedContext = new CliContext(this.cliContext);
		}

		if (cliRequestedContext.getIg() == null) {
			if ("default".equals(canonical) || canonical == null || mainEngine.getCanonicalResource(canonical, cliRequestedContext.getFhirVersion()) != null) {
				cliRequestedContext.setIg(this.getFhirCorePackage(cliRequestedContext));
			} else {
				final Optional<IgOfCanonical> igOfCanonical = this.findIgOfCanonical(canonical,
																										 cliRequestedContext.getFhirVersion());
				if (igOfCanonical.isPresent()) {
					cliRequestedContext.setFhirVersion(igOfCanonical.get().fhirVersion());
					cliRequestedContext.setIg(igOfCanonical.get().ig()); // set the ig in the cliContext that hashCode will be set
				}
			}
		}

		if (reload) {
			this.setInitialized(true);
		}

		if (this.matchboxFhirProperties.getContext().isOnlyOneEngine()) {
			if (create && cliRequestedContext.getIg() != null) {
				try {
					mainEngine.getIgLoader().loadIg(mainEngine.getIgs(), mainEngine.getBinaries(), cliRequestedContext.getIg(), true);
				} catch (final Exception e) {
					log.error("Error generating matchbox engine due to igLoader", e);
				}
			}
			return mainEngine;
		}

		// check if we have already a validator in cache for that
		final String sessionId = cliRequestedContext.sessionId();
		final MatchboxEngine matchboxEngine = this.engineCache.fetchEngine(sessionId);
		if (matchboxEngine != null && !reload) {
			log.info("Using cached validate engine {} with parameters {}",
						(cliRequestedContext.getIg() != null ? "for " + cliRequestedContext.getIg() : ""),
						sessionId);
			// Runtime runtime = Runtime.getRuntime();
			// runtime.gc();
			return matchboxEngine;
		}
		if (!create || cliRequestedContext.getIg() == null) {
			return null;
		}

		// create a new validator and cache it temporarily, unless another request is creating it
		final CompletableFuture<MatchboxEngine> creation = new CompletableFuture<>();
		final CompletableFuture<MatchboxEngine> otherCreation = this.enginesInCreation.putIfAbsent(sessionId, creation);
		if (otherCreation != null) {
			log.info("Waiting for the creation of the validate engine for {} with parameters {}",
						cliRequestedContext.getIg(), sessionId);
			return awaitCreation(otherCreation);
		}
		try {
			// the other request may have cached the engine after the check above
			MatchboxEngine created = reload ? null : this.engineCache.fetchEngine(sessionId);
			if (created == null) {
				created = this.createCachedMatchboxEngine(cliRequestedContext);
			}
			creation.complete(created);
			return created;
		} catch (final Throwable e) {
			creation.completeExceptionally(e);
			throw e;
		} finally {
			this.enginesInCreation.remove(sessionId, creation);
		}
	}

	/**
	 * Waits for the engine that another request creates.
	 */
	private static @Nullable MatchboxEngine awaitCreation(final CompletableFuture<MatchboxEngine> creation)
		throws MatchboxEngineCreationException {
		try {
			return creation.get();
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MatchboxEngineCreationException(e);
		} catch (final ExecutionException e) {
			if (e.getCause() instanceof final RuntimeException runtimeException) {
				throw runtimeException;
			}
			throw new MatchboxEngineCreationException(e.getCause());
		}
	}

	/**
	 * Creates the engine for the IG of the cliContext and caches it temporarily.
	 */
	private @Nullable MatchboxEngine createCachedMatchboxEngine(final CliContext cliRequestedContext)
		throws MatchboxEngineCreationException {
		log.info("Creating new cached validate engine {} with parameters {}",
					 (cliRequestedContext.getIg() != null ? "for " + cliRequestedContext.getIg() : ""),
					 cliRequestedContext.sessionId());
		final MatchboxEngine baseEngine = this.baseEngineFor(cliRequestedContext);
		if (baseEngine == null) {
			return null;
		}
		final var created = this.createMatchboxEngine(baseEngine, cliRequestedContext.getIg(), cliRequestedContext);
		this.engineCache.cacheTransientEngine(cliRequestedContext, created);
		// Runtime runtime = Runtime.getRuntime();
		// runtime.gc();
		return created;
	}

	/**
	 * Returns the engine that the engine for the cliContext is copied from: the main engine, or a new engine if the
	 * FHIR version of the cliContext is another one. {@code null} if that engine cannot be created.
	 */
	private @Nullable MatchboxEngine baseEngineFor(final CliContext cliContext) {
		if (cliContext.getFhirVersion().equals(mainEngine.getVersion())) {
			return mainEngine;
		}
		log.debug("Creating base engine {} with fhir Version {}",
					 (cliContext.getIg() != null ? "for " + cliContext.getIg() : ""),
					 cliContext.getFhirVersion());
		final Callable<MatchboxEngine> baseEngine = BASE_ENGINES.get(cliContext.getFhirVersion());
		if (baseEngine == null) {
			log.error("FHIR version not yet supported in mixed mode, needs to be added for version {}",
						 cliContext.getFhirVersion());
			return null;
		}
		try {
			return baseEngine.call();
		} catch (final Exception e) {
			log.error("Error generating matchbox engine", e);
			return null;
		}
	}

	/**
	 * Returns the FHIR version of the installed package of an IG ({@code id#version} or {@code id}), or empty if it
	 * isn't installed or no engine can be created for its FHIR version. The result is cached until packages are
	 * installed or uninstalled, unless it is empty.
	 */
	public Optional<String> findFhirVersionOfIg(final @Nonnull String ig) {
		// if packages are installed or uninstalled during the lookup, the result goes to the replaced map
		final Map<String, String> fhirVersions = this.fhirVersionsOfIgs;
		final int separator = ig.indexOf('#');
		final String version = separator < 0 ? "" : ig.substring(separator + 1).strip();
		final String key = (separator < 0 ? ig : ig.substring(0, separator)).strip() + "#"
			+ (version.isEmpty() ? "latest" : version);
		final String cached = fhirVersions.get(key);
		if (cached != null) {
			return Optional.of(cached);
		}
		final Optional<String> fhirVersion = this.findInstalledPackage(ig)
			.map(InstalledPackage::fhirVersion)
			.filter(BASE_ENGINES::containsKey);
		// a version like 1.0.x isn't cached: there are many ways to write it
		if (fhirVersion.isPresent() && !version.endsWith(".x")) {
			fhirVersions.put(key, fhirVersion.get());
		}
		return fhirVersion;
	}

	public String getSessionId(final MatchboxEngine engine) {
		return this.engineCache.findSessionId(engine);
	}

	/**
	 * Called after an ImplementationGuide has been uninstalled, so that any engine that had it loaded is not kept
	 * around with stale content.
	 * <p>
	 * In 'onlyOneEngine' mode, there is a single shared engine that cannot selectively unload a package, so it is
	 * fully recreated and repopulated with the packages that remain in the database (i.e. everything except the
	 * one that was just uninstalled).
	 *
	 * @param packageId      the id of the uninstalled package.
	 * @param packageVersion the version of the uninstalled package.
	 */
	public void onImplementationGuideUninstalled(final String packageId, final String packageVersion) {
		this.enginesLock.writeLock().lock();
		try {
			this.onInstalledPackagesChanged();
			// the package isn't shared anymore with the engines that are created from now on
			this.sharedPackageResources.evict(packageId + "#" + packageVersion);
			if (this.matchboxFhirProperties.getContext().isOnlyOneEngine()) {
				log.info("Recreating the main engine after uninstalling package {}#{} (onlyOneEngine mode)", packageId, packageVersion);
				final MatchboxEngine engine = this.getMatchboxEngineNotLocked(null, this.cliContext, false, true);
				final List<NpmPackageVersionEntity> packages = this.myNpmPackageVersionDao
					.findAll(Sort.by(Sort.Direction.ASC, "myPackageId", "myVersionId"));
				for (final NpmPackageVersionEntity npmPackage : packages) {
					try {
						engine.loadPackage(npmPackage.getPackageId(), npmPackage.getVersionId());
					} catch (final Exception e) {
						log.error("Error loading package " + npmPackage.getPackageId() + " " + npmPackage.getVersionId(), e);
					}
				}
			} else {
				final int evicted = this.engineCache.evictEnginesWithPackage(packageId, packageVersion);
				if (evicted > 0) {
					log.info("Evicted {} cached engine(s) that had package {}#{} loaded", evicted, packageId, packageVersion);
				}
			}
		} finally {
			this.enginesLock.writeLock().unlock();
		}
	}

	/**
	 * Called after packages have been installed or uninstalled (and committed), so that the IG of the canonicals is
	 * looked up again.
	 */
	public void onInstalledPackagesChanged() {
		this.igsOfCanonicals = new ConcurrentHashMap<>();
		this.fhirVersionsOfIgs = new ConcurrentHashMap<>();
	}

	/**
	 * Returns the IG (packageId#version) and the FHIR version of the installed package with the canonical, or empty if
	 * no installed package has it. The result is cached until packages are installed or uninstalled.
	 */
	private Optional<IgOfCanonical> findIgOfCanonical(final String canonical, final String fhirVersion) {
		// if packages are installed or uninstalled during the lookup, the result goes to the replaced map
		final Map<String, Optional<IgOfCanonical>> igsOfCanonicals = this.igsOfCanonicals;
		final String key = fhirVersion + " " + canonical;
		final Optional<IgOfCanonical> cached = igsOfCanonicals.get(key);
		if (cached != null) {
			return cached;
		}
		NpmPackageVersionResourceEntity npm = loadPackageAssetByUrl(canonical, FhirVersionEnum.forVersionString(fhirVersion));
		if (npm == null) {
			npm = loadPackageAssetByUrl(canonical);
		}
		final Optional<IgOfCanonical> igOfCanonical = (npm == null) ? Optional.empty()
			: Optional.of(new IgOfCanonical(npm.getPackageVersion().getPackageId() + "#" + npm.getPackageVersion().getVersionId(),
													  npm.getFhirVersion().getFhirVersionString()));
		igsOfCanonicals.put(key, igOfCanonical);
		return igOfCanonical;
	}

	/**
	 * An installed package.
	 *
	 * @param id          the package id.
	 * @param version     the installed version.
	 * @param fhirVersion the FHIR version of the package, e.g. {@code 4.0.1}.
	 */
	public record InstalledPackage(String id, String version, String fhirVersion) {
		/**
		 * Returns the package as {@code id#version}, as the IG of a {@link CliContext}.
		 */
		public String ig() {
			return this.id + "#" + this.version;
		}
	}

	/**
	 * Returns the installed package for an IG given as {@code id#version} or {@code id}, or empty if it is not
	 * installed. Without a version (or with {@code latest}) it is the current version of the package, a version like
	 * {@code 3.3.x} is the latest installed 3.3 version.
	 */
	public Optional<InstalledPackage> findInstalledPackage(final @Nonnull String ig) {
		final int separator = ig.indexOf('#');
		final String id = (separator < 0 ? ig : ig.substring(0, separator)).strip();
		final String requestedVersion = separator < 0 ? "" : ig.substring(separator + 1).strip();
		if (id.isEmpty()) {
			return Optional.empty();
		}
		final String version = requestedVersion.isEmpty() ? "latest" : requestedVersion;
		return new TransactionTemplate(this.myTxManager).execute(
			tx -> ((JpaPackageCache) this.myPackageCacheManager).findPackageVersionFromCacheOnly(id, version)
				.map(entity -> new InstalledPackage(entity.getPackageId(),
																entity.getVersionId(),
																entity.getFhirVersion().getFhirVersionString())));
	}

	public MatchboxEngineCache getSessionCache() {
		return this.engineCache;
	}

	/**
	 * Returns the number of engines that are being created.
	 */
	public int numberOfEnginesInCreation() {
		return this.enginesInCreation.size();
	}

	public boolean isInitialized() {
		return initialized;
	}

	public void setInitialized(boolean initialized) {
		this.initialized = initialized;
	}

	private String getTxCachePath(String txServer) {
		String path = System.getenv("HOME");
		if (path == null || path.isEmpty()) {
			path = System.getProperty("user.dir");
		}
		String md5Hex = DigestUtils.md5Hex(txServer).toLowerCase();
		if (path==null) {
			path = "";
		}
		if (!path.endsWith(File.separator)) {
			path += File.separator;
		}
		return path +"txCache" +File.separator + md5Hex;
	}

	/**
	 * Configures the validation engine with the cliContext parameters.
	 *
	 * @param validator Thr validation engine.
	 * @param cli       The cliContext parameters.
	 * @throws MatchboxEngineCreationException if the engine cannot be configured.
	 */
	private void configureValidationEngine(final MatchboxEngine validator,
														final CliContext cli) throws MatchboxEngineCreationException {
		log.info("Terminology server {}", cli.getTxServer());
		if (cli.getTxServer() == null) {
			throw new MatchboxEngineCreationException("Terminology server is not set, you need to set it in the configuration file.");
		}
		if ("n/a".equals(cli.getTxServer())) {
			validator.getContext().setCanRunWithoutTerminology(true);
			validator.getContext().setNoTerminologyServer(true);
		} else {
			// we need really to do it explicitly
			validator.getContext().setCanRunWithoutTerminology(false);
			validator.getContext().setNoTerminologyServer(false);

			try {
				TerminologyClientContext.setAllowNonConformantServers(true);
				TerminologyClientContext.setCanAllowNonConformantServers(true);
				// Currently all terminology clients are to R4 for version greater than R4
				final String txver = validator.setTerminologyServer(cli.getTxServer(), cli.getTxLog(), FhirPublication.R4,
					MatchboxEngine.getTxEcosystem(cli.getTxServer(), cli.isTxUseEcosystem()));
				log.debug("Version of the terminology server: {}", txver);
			} catch (final Exception e) {
				throw new TerminologyServerException("Error while setting the terminology server: " + e.getMessage(), e);
			}
			try {
				if (cli.getTxServerCache()) {
					validator.useTxCacheFolder(getTxCachePath(cli.getTxServer()));
				} else {
					validator.disableTxCache();
				}
			} catch (final Exception e) {
				throw new TerminologyServerException("Error while setting the terminology server cache: " + getTxCachePath(cli.getTxServer()), e);
			}

			try {
				if (cli.isClearTxCache()) {
					validator.getContext().getTxCache().clear();
			  	}
			} catch (final Exception e) {
				throw new TerminologyServerException("Error while setting while trying to clear the terminology cache", e);
			}

		}

		validator.setDebug(cli.isDoDebug());
		validator.getContext().setLogger(new EngineLoggingService());

		validator.getDefaultInstanceValidatorParameters().setQuestionnaireMode(cli.getQuestionnaireMode());
		validator.getDefaultInstanceValidatorParameters().setLevel(cli.getLevel());
		validator.setDoNative(cli.isDoNative());
		validator.getDefaultInstanceValidatorParameters().setHintAboutNonMustSupport(cli.isHintAboutNonMustSupport());
		validator.setAnyExtensionsAllowed(false);
		if (cli.getExtensions() != null) {
			for (final String s : cli.getExtensions()) {
				if ("any".equals(s)) {
					validator.setAnyExtensionsAllowed(true);
				} else {
					validator.getExtensionDomains().add(s);
				}
			}
		}
		validator.setLanguage(cli.getLang());
		validator.setLocale(Locale.forLanguageTag(cli.getLocale()));
		if (cli.getSnomedCT() != null) {
			validator.setSnomedExtension(cli.getSnomedCT());
		}
		validator.setDisplayWarnings(cli.isDisplayIssuesAreWarnings());
		validator.getDefaultInstanceValidatorParameters().setAssumeValidRestReferences(cli.isAssumeValidRestReferences());
		validator.getDefaultInstanceValidatorParameters().setShowMessagesFromReferences(cli.isShowMessagesFromReferences());
		validator.getDefaultInstanceValidatorParameters().setDoImplicitFHIRPathStringConversion(cli.isDoImplicitFHIRPathStringConversion());
		validator.getDefaultInstanceValidatorParameters().setHtmlInMarkdownCheck(cli.getHtmlInMarkdownCheck());
		validator.setNoExtensibleBindingMessages(cli.isNoExtensibleBindingMessages());
		validator.getDefaultInstanceValidatorParameters().setNoUnicodeBiDiControlChars(cli.isNoUnicodeBiDiControlChars());
		validator.getDefaultInstanceValidatorParameters().setNoInvariants(cli.isNoInvariants());
		validator.getDefaultInstanceValidatorParameters().setWantInvariantsInMessages(cli.isWantInvariantsInMessages());
		validator.getDefaultInstanceValidatorParameters().setSecurityChecks(cli.isSecurityChecks());
		validator.getDefaultInstanceValidatorParameters().setCrumbTrails(cli.isCrumbTrails());
		validator.getDefaultInstanceValidatorParameters().setShowMessageIds(cli.isShowMessageIds());
		validator.getDefaultInstanceValidatorParameters().setForPublication(cli.isForPublication());
		validator.setShowTimes(true);
		validator.getDefaultInstanceValidatorParameters().setAllowExampleUrls(cli.isAllowExampleUrls());
		validator.getDefaultInstanceValidatorParameters().setCheckIPSCodes(cli.isCheckIpsCodes());
		if (cli.getBundle() != null) {
			validator.getDefaultInstanceValidatorParameters().setQuestionnaireMode(cli.getQuestionnaireMode());
			String[] bundle = cli.getBundle().split(" ");
			if (bundle.length != 2) {
				log.error("Bundle parameter must have two values, the rule and the profile, ignoring the bundle parameter");
			} else {
				String rule = bundle[0];
				String profile = bundle[1];
				validator.getDefaultInstanceValidatorParameters().getBundleValidationRules().add(new org.hl7.fhir.services.validation.BundleValidationRule().setRule(rule).setProfile(profile));
			}
		}
		try {
			if (cli.getBestPracticeWarningLevel() != null) {
				validator.getDefaultInstanceValidatorParameters().setBestPracticeLevel(cli.getBestPracticeWarningLevel());
			}
			if (cli.getResourceIdStatus() != null) {
				validator.getDefaultInstanceValidatorParameters().setResourceIdRule(cli.getResourceIdStatus());
			}
		} catch (final IllegalArgumentException e) {
			throw new MatchboxEngineCreationException(e.getMessage(), e);
		}
	    ReferenceValidationPolicy refpol = ReferenceValidationPolicy.CHECK_VALID;
		if (!cli.isDisableDefaultResourceFetcher()) {
			StandAloneValidatorFetcher fetcher = new StandAloneValidatorFetcher(validator.getPcm(), validator.getContext(),
					validator);
			validator.setFetcher(fetcher);
			validator.getContext().setLocator(fetcher);
			validator.setPolicyAdvisor(fetcher);
			if (cli.isCheckReferences()) {
				fetcher.setReferencePolicy(ReferenceValidationPolicy.CHECK_VALID);
			} else {
				fetcher.setReferencePolicy(ReferenceValidationPolicy.IGNORE);
			}
			fetcher.getCheckReferencesTo().addAll(cli.getCheckReferencesTo() != null ? new HashSet<>(Arrays.asList(cli.getCheckReferencesTo())) : Collections.emptySet());
			fetcher.setResolutionContext(cli.getResolutionContext());
		} else {
			DisabledValidationPolicyAdvisor fetcher = new DisabledValidationPolicyAdvisor();
			validator.setPolicyAdvisor(fetcher);
			refpol = ReferenceValidationPolicy.CHECK_TYPE_IF_EXISTS;
		}
		validator.getPolicyAdvisor().setPolicyAdvisor(new ValidationPolicyAdvisor(validator.getPolicyAdvisor() == null ? refpol : validator.getPolicyAdvisor().getReferencePolicy(), cli.getCheckReferencesTo() != null ? new HashSet<>(Arrays.asList(cli.getCheckReferencesTo())) : Collections.emptySet()));

		if (cli.getJurisdiction() != null) {
			validator.getDefaultInstanceValidatorParameters().setJurisdiction(cli.getJurisdiction());
		}
		// TerminologyCache.setNoCaching(cliContext.isNoInternalCaching());

		// Configure which warnings will be suppressed in the validation results
		final Map<String, Set<String>> suppressedWarnings = Objects.requireNonNullElseGet(
			this.matchboxFhirProperties.getContext().getSuppressWarnInfo(),
			Collections::emptyMap
		);
		final Map<String, Set<String>> suppressedError = Objects.requireNonNullElseGet(
			this.matchboxFhirProperties.getContext().getSuppressError(),
			Collections::emptyMap
		);

		boolean apiDefinedWarnInfos = cli.getSuppressWarnInfos() != null;
		boolean apiDefinedErrors = cli.getSuppressErrors() != null;

		if (apiDefinedWarnInfos) {
			Arrays.stream(cli.getSuppressWarnInfos())
				.forEach(pattern -> this.addSuppressedWarnInfoToEngine(pattern, validator));
			log.info("Suppressing info/warnings over API, not using configuration file");
		}
		if (apiDefinedErrors) {
			Arrays.stream(cli.getSuppressErrors())
				.forEach(pattern -> this.addSuppressedErrorToEngine(pattern, validator));
			log.info("Suppressing error over API, not using configuration file");
		}

		if (this.matchboxFhirProperties.getContext().isOnlyOneEngine()) {
			// If we only have one engine, then ignore all warnings that are defined in the configuration file
			if (!apiDefinedWarnInfos) {
				suppressedWarnings.values().stream()
					.flatMap(Set::stream)
					.forEach(pattern -> this.addSuppressedWarnInfoToEngine(pattern, validator));
			}
			if (!apiDefinedErrors) {
				suppressedError.values().stream()
					.flatMap(Set::stream)
					.forEach(pattern -> this.addSuppressedErrorToEngine(pattern, validator));
			}
		} else {
			// Otherwise, only ignore the warnings that are defined for the IGs that have been loaded in the engine
			// Note: we remove the hash in the package, because the hash is also removed when reading the YAML
			//       configuration file.
			validator.getContext().getLoadedPackages().stream()
				.map(pkg -> pkg.replace("#", ""))
				.forEach(ig -> {
					if (!apiDefinedWarnInfos) {
						suppressedWarnings.getOrDefault(ig, Collections.emptySet())
							.forEach(pattern -> this.addSuppressedWarnInfoToEngine(pattern, validator));
						}
					if (!apiDefinedErrors) {
						suppressedError.getOrDefault(ig, Collections.emptySet())
							.forEach(pattern -> this.addSuppressedErrorToEngine(pattern, validator));
					}
			});
			validator.getContext().getLoadedPackages().stream().filter(pkg -> pkg.contains("#"))
				.map(pkg -> pkg.substring(0, pkg.indexOf("#")))
				.map(pkg -> pkg.replace("#", ""))
				.forEach(ig -> {
					if (!apiDefinedWarnInfos) {
						suppressedWarnings.getOrDefault(ig, Collections.emptySet())
							.forEach(pattern -> this.addSuppressedWarnInfoToEngine(pattern, validator));
					}
					if (!apiDefinedErrors) {
						suppressedError.getOrDefault(ig, Collections.emptySet())
							.forEach(pattern -> this.addSuppressedErrorToEngine(pattern, validator));
					}
				});
		}
	}

	private void addSuppressedWarnInfoToEngine(final @Nonnull String pattern,
															 final @Nonnull MatchboxEngine engine) {
		if (pattern.startsWith("regex:")) {
			// If it starts with "regex:", then remove the prefix and add it as a regex pattern
			engine.addSuppressedWarnInfoPattern(pattern.substring(6));
			return;
		}
		// Otherwise, add it as a simple string pattern
		engine.addSuppressedWarnInfo(pattern);
	}

	/**
	 * Adds a suppressed error pattern to the engine.
	 *
	 * @param pattern messageId@^regexPath
	 * @param engine  The engine to add the pattern to.
	 */
	private void addSuppressedErrorToEngine(final @Nonnull String pattern,
															 final @Nonnull MatchboxEngine engine) {
		if (pattern.contains("@")) {
			String id = pattern.substring(0, pattern.indexOf("@"));
			String path = pattern.substring(pattern.indexOf("@")+1);
			if (path.startsWith("^")) {
				path = path.substring(1);
				engine.addSuppressedError(id, path);
			} else {
				log.error("Suppress error pattern '{}' only supports regex with @^ pattern, ignoring it", pattern);
			}
		} else
			engine.addSuppressedError(pattern, ".*");
	}

	public INpmPackageVersionResourceDao getMyPackageVersionResourceDao() {
		return this.myPackageVersionResourceDao;
	}

	public PlatformTransactionManager getMyTxManager() {
		return this.myTxManager;
	}
}
