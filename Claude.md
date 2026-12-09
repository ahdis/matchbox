# Matchbox Project Overview

## What is Matchbox?

Matchbox validation and mapping platform that provides:
- **FHIR validation** against profiles and implementation guides
- **FHIR mapping language** transformations (StructureMap)
- **CDA to FHIR** transformation support
- **Questionnaire** form filling capabilities
- **Terminology services** integration
- **AI-powered validation** assistance

## Project Structure

The project consists of three main components:

```
matchbox/
├── matchbox-engine/          # Core FHIR validation and transformation library
├── matchbox-server/          # Full FHIR server with REST API
├── matchbox-frontend/        # Angular web UI
└── docs/                     # MkDocs documentation
```

## Component Details

### 1. matchbox-engine (Core Library)

**Purpose**: Reusable Java library for FHIR validation and transformation

**Technology Stack**:
- Java 17 (compiled for release 17, as org.hl7.fhir.core 7)
- Spring Framework 7.0.10
- HAPI FHIR 9.0.0
- HL7 FHIR Core 7.0.10 (official FHIR validator), based on the versionless R6 modules (`org.hl7.fhir.model`,
  `org.hl7.fhir.services`, `org.hl7.fhir.standalone`) instead of `org.hl7.fhir.r5`

**Key Capabilities**:
- FHIR resource validation (R4, R5, R4B)
- StructureMap-based transformations
- CDA to FHIR conversion
- FHIR package loading and management


**Key Classes**:
```
ch.ahdis.matchbox.engine/
├── MatchboxEngine             # Core engine class
└── R6Model                    # Converts between the HAPI R5 model and the R6 model of core 7
org.hl7.fhir.*                 # Patched org.hl7.fhir.core classes (marked "matchbox patch"), copied by updatehapi.sh
```

The engine API uses the HAPI R4 model (`org.hl7.fhir.r4.model`) and, where it exposes the validator's model, the R6 model
(`org.hl7.fhir.model.core`, `org.hl7.fhir.model.fml.StructureMap`), with overloads for the HAPI R5 model.

**Testing**:
- JUnit 5 for unit tests
- XMLUnit for XML comparisons
- Comprehensive validation test suites for R4/R5

**Build**:
```bash
cd matchbox-engine
mvn clean install
```

### 2. matchbox-server (FHIR Server)

**Purpose**: Production-ready FHIR API support

**Technology Stack**:
- Java 21
- Spring Boot 4.0.9
- HAPI FHIR JPA Server 9.0.0
- Embedded Tomcat 11.0.27
- Hibernate ORM 7.2
- H2 (default) / PostgreSQL (production)

**Key Features**:
- Full FHIR REST API (R4, R5, R4B)
- `$validate` operation with detailed outcomes
- `$transform` operation for StructureMap transformations
- `$convert` operation for CDA conversion
- `$snapshot` operation for profile expansion
- AI-powered validation (LangChain4j integration)
- Model Context Protocol (MCP) server support

**Configuration**:
- Context path: `/matchbox` or `/matchboxv3`
- Default port: 8080
- Config file: `application.yaml`
- Environment variables supported
- Static files: `/static/` (Angular frontend)

**Main Entry Point**:
- `ca.uhn.fhir.jpa.starter.Application`

**Key Packages**:
```
ch.ahdis.matchbox/
├── config/                    # Spring Boot configuration
├── providers/                 # FHIR operation providers
│   ├── ValidationProvider     # $validate operation
│   ├── StructureMapProvider   # $transform operation
│   └── ConvertProvider        # $convert operation
├── interceptors/              # Request/response processing
│   ├── MatchboxValidationInterceptor
│   ├── MappingLanguageInterceptor
│   └── HttpReadOnlyInterceptor
├── terminology/               # Terminology services
├── packages/                  # FHIR package management
├── mcp/                       # Model Context Protocol
└── util/                      # Utilities
```

**Database Configuration**:

*H2 (Default - Development)*:
```yaml
spring:
  datasource:
    url: jdbc:h2:file:./database/h2
```

*PostgreSQL (Production)*:
```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/matchbox
    username: matchbox
    password: matchbox
    driverClassName: org.postgresql.Driver
  jpa:
    properties:
      hibernate.dialect: ca.uhn.fhir.jpa.model.dialect.HapiFhirPostgresDialect
```

**Build & Run**:
```bash
# Build with frontend
cd matchbox-frontend
npm install
npm run build

cd ../matchbox-server
mvn clean install

# Run
java -jar target/matchbox.jar

# Or with Maven
mvn spring-boot:run
```

**Docker Deployment**:
```bash
# Basic deployment
docker run -p 8080:8080 ghcr.io/ahdis/matchbox:latest

# With PostgreSQL
cd matchbox-server/with-postgres
docker-compose up

# With pre-loaded implementation guides
cd matchbox-server/with-preload
docker-compose up
```

**Available Docker Configurations**:
- `with-postgres/` - PostgreSQL database
- `with-preload/` - Pre-loaded Swiss IGs
- `with-ch/` - Swiss EPR configuration
- `with-ca/` - Canadian configuration
- `with-ips/` - International Patient Summary
- `with-cda/` - CDA transformation support
- `with-gazelle/` - IHE Gazelle integration

### 3. matchbox-frontend (Angular Web UI)

**Purpose**: Modern web interface for FHIR validation and transformation

**Technology Stack**:
- Angular 22
- TypeScript 6.0
- Angular Material 22
- fhir-kit-client 2.0
- FHIRPath.js 5.2
- Ace Editor 1.43 (code editing)
- NGX-Translate 18 (i18n)

**Key Features**:
- Interactive FHIR validation with real-time feedback
- StructureMap editor and transformation testing
- Implementation guide browser
- Resource upload and management
- Questionnaire form filling
- FHIRPath expression evaluation
- Multi-language support (i18n)

**Module Structure**:
```
src/app/
├── validate/                  # Validation UI
├── transform/                 # Transformation UI
├── mapping-language/          # StructureMap editor
├── igs/                       # Implementation guides browser
├── upload/                    # Resource upload
├── settings/                  # Server settings
├── capability-statement/      # Capability statement viewer
├── shared/                    # Shared components
└── util/                      # Utility services
```

**Development Server**:
```bash
cd matchbox-frontend
npm install
npm start
# Opens on http://localhost:4200
# Proxies API calls to http://localhost:8080
```

**Build for Production**:
```bash
npm run build
# Output: ../matchbox-server/src/main/resources/static
```

**Testing**:
```bash
# Unit tests
npm test

# E2E tests
npm run e2e

# Linting
npm run lint
```

**Configuration**:
- `angular.json` - Angular CLI configuration
- `src/proxy.conf.json` - Dev server proxy
- `src/environments/` - Environment-specific settings
- `tsconfig.json` - TypeScript compiler options

## Development Workflow

### Initial Setup

```bash
# Clone repository
git clone https://github.com/ahdis/matchbox.git
cd matchbox

# Build engine
cd matchbox-engine
mvn clean install

# Build and run server
cd ../matchbox-server
mvn spring-boot:run
```

### Frontend Development

```bash
# Terminal 1: Run backend
cd matchbox-server
mvn spring-boot:run

# Terminal 2: Run frontend dev server
cd matchbox-frontend
npm install
npm start
# Visit http://localhost:4200
```

### Full Build (Backend + Frontend)

```bash
# Build frontend and copy to server resources
cd matchbox-frontend
npm install
npm run build

# Build server with embedded frontend
cd ../matchbox-server
mvn clean install

# Run
java -jar target/matchbox.jar
# Visit http://localhost:8080/matchboxv3
```

## Testing

### Backend Tests

```bash
# All tests
mvn clean test

# Specific test class
mvn -Dtest=MatchboxApiR4Test test

# Integration tests
mvn verify
```

**Key Test Classes**:
- `MatchboxApiR4Test` - R4 API tests
- `MatchboxApiR5Test` - R5 API tests
- `ValidationClient` - Validation testing utilities
- `TransformTest` - StructureMap transformation tests
- `GazelleApiR4Test` - IHE Gazelle integration tests

### Test Implementation Guide (`matchbox.health.test.ig.r4`)

Tests that need an IG (profiles, examples, a package to load into an engine) should use the Matchbox test IG instead of
a real IG, so they don't depend on the content of external packages:

- **Source**: https://github.com/ahdis/matchbox-test-ig (usually checked out next to this repository, as
  `../matchbox-test-ig`), FSH/SUSHI + IG Publisher, canonical `http://matchbox.health/ig/test/r4`, FHIR 4.0.1,
  depends on `hl7.fhir.uv.xver-r5.r4#0.1.0`, `hl7.terminology.r4` and `hl7.fhir.uv.extensions.r4`
- **Package**: `matchbox.health.test.ig.r4-0.3.2.tgz` (the `output/package.tgz` of the IG Publisher build), copied to
  - `matchbox-server/src/test/resources/`: loaded in `application-test-r4.yaml` (`classpath:/…`), used by
    `MatchboxApiR4Test`, `GazelleApiR4Test`, `MbInstalledStructureDefinitionIsCurrentTest`
  - `matchbox-engine/src/test/resources/`: loaded with `MatchboxEngine.loadPackage(InputStream)`, see `Issue608Test`
- **Content**: profiles `practitioner-identifier-required`, `practitioner-identifier-version-different-then-ig`,
  `encounter-ext-r5` (R5 extensions in R4), `document-bundleA`/`B`/`C` and `document-compositionA`/`B`/`C`, examples
  and TestScripts
- **Dependencies**: the test IG and matchbox-engine (`PACKAGE_R4_TERMINOLOGY`, `PACKAGE_R4_UV_EXTENSIONS` in
  `MatchboxEngine`) both use the latest version of `hl7.terminology.r4` and `hl7.fhir.uv.extensions.r4`, and it has
  to be the same one: with another version the test server downloads the packages from the registry at startup.
  When a new version of one of the two packages is released, update the bundled package and the test IG (new
  version with the same dependency) in the same pull request
- **Changes**: add what the test needs to the test IG, raise the version in `sushi-config.yaml` (every build that
  goes into this repository has its own version, see the README and `CHANGELOG.md` of the test IG), build it, run
  its `dist.sh` (checks the dependencies, copies the new package to both test resource folders and removes the old
  one) and update the references to the version (e.g. grep for `matchbox.health.test.ig.r4`)

## Configuration

### Key Application Properties

**application.yaml** (located in `matchbox-server/src/main/resources/`):

```yaml
server:
  servlet:
    context-path: /matchboxv3
  port: 8080

spring:
  datasource:
    url: jdbc:h2:file:./database/h2
    username: sa
    password: null
    driverClassName: org.h2.Driver

hapi:
  fhir:
    fhir_version: R4
    server_address: http://localhost:8080/matchboxv3/fhir
    allow_external_references: true
    delete_expunge_enabled: true
    openapi_enabled: true

matchbox:
  fhir:
    context:
      txServer: http://tx.fhir.org
      igsPreloaded:
        - hl7.fhir.r4.core#4.0.1
```

### Environment Variables

```bash
# Override server port
SERVER_PORT=8888

# PostgreSQL configuration
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/matchbox
SPRING_DATASOURCE_USERNAME=matchbox
SPRING_DATASOURCE_PASSWORD=matchbox

# Terminology server
MATCHBOX_FHIR_CONTEXT_TXSERVER=http://tx.fhir.org

# AI/LLM configuration
MATCHBOX_FHIR_CONTEXT_LLM_PROVIDER=openai
MATCHBOX_FHIR_CONTEXT_LLM_MODELNAME=gpt-4
MATCHBOX_FHIR_CONTEXT_LLM_APIKEY=sk-...
```

### Docker Volume Mounts

```bash
docker run -d \
  -p 8080:8080 \
  -v $(pwd)/config:/config \
  -v $(pwd)/database:/database \
  ghcr.io/ahdis/matchbox:latest
```

## API Endpoints

### FHIR Operations

- `POST /matchboxv3/fhir/StructureDefinition/$validate`
  - Validate FHIR resources against profiles

- `POST /matchboxv3/fhir/StructureMap/$transform`
  - Transform resources using StructureMap

- `POST /matchboxv3/fhir/StructureDefinition/$convert`
  - Convert CDA documents to FHIR

- `GET /matchboxv3/fhir/StructureDefinition/{id}/$snapshot`
  - Generate snapshot from differential

- `GET /matchboxv3/fhir/metadata`
  - Server capability statement

### OpenAPI Documentation

- Swagger UI: `http://localhost:8080/matchboxv3/swagger-ui.html`
- OpenAPI spec: `http://localhost:8080/matchboxv3/v3/api-docs`

### Actuator Endpoints

- Health: `/matchboxv3/actuator/health`
- Metrics: `/matchboxv3/actuator/metrics`
- Info: `/matchboxv3/actuator/info`

## Important Files & Locations

### Backend

| File/Directory | Purpose |
|----------------|---------|
| `pom.xml` | Parent Maven configuration |
| `matchbox-engine/pom.xml` | Engine build configuration |
| `matchbox-server/pom.xml` | Server build configuration |
| `matchbox-server/src/main/resources/application.yaml` | Main configuration |
| `matchbox-server/src/main/resources/logback.xml` | Logging configuration |
| `matchbox-server/src/main/java/ca/uhn/fhir/jpa/starter/Application.java` | Main entry point |
| `matchbox-server/Dockerfile` | Docker image definition |
| `matchbox-server/with-*/` | Docker Compose examples |

### Frontend

| File/Directory | Purpose |
|----------------|---------|
| `matchbox-frontend/package.json` | npm dependencies |
| `matchbox-frontend/angular.json` | Angular CLI configuration |
| `matchbox-frontend/tsconfig.json` | TypeScript configuration |
| `matchbox-frontend/src/main.ts` | Frontend entry point |
| `matchbox-frontend/src/app/app.module.ts` | Root Angular module |
| `matchbox-frontend/src/proxy.conf.json` | Dev server proxy |
| `matchbox-frontend/src/assets/` | Static assets, i18n |

### Documentation

| File/Directory | Purpose |
|----------------|---------|
| `README.md` | Project overview |
| `docs/` | ProperDocs documentation |
| `properdocs.yml` | Documentation configuration |
| `docs/tutorials/` | Tutorials: lessons to get started |
| `docs/how-to/` | How-to guides: steps to reach a specific goal |
| `docs/reference/` | Reference: configuration, FHIR operations, Docker image, Java API |
| `docs/explanation/` | Explanation: background and design |
| `docs/changelog.md` | Changelog |

The documentation follows the [Diátaxis](https://diataxis.fr) framework: every page belongs to exactly one of the
four sections above, and new pages must be added to the `nav` of `properdocs.yml`. When a page is moved, add a redirect
from its old address in `properdocs.yml` (`redirects` plugin).

## CI/CD Pipeline

GitHub Actions workflows (`.github/workflows/`):

- **maven.yml** - Maven build and test
- **integration_tests.yml** - Integration tests
- **angular_build.yml** - Frontend build
- **angular_test.yml** - Frontend tests
- **documentation.yml** - Docs deployment
- **googleregistry.yml** - Docker image publishing
- **central_repository.yml** - Maven Central publishing

## Git Remotes & Pull Requests

The `upstream` remote points to `hapifhir/hapi-fhir-jpaserver-starter`, which is the upstream HAPI FHIR starter project. The `origin` remote points to `ahdis/matchbox`. **Always create PRs against `ahdis/matchbox`** — use `gh pr create --repo ahdis/matchbox` to ensure the PR targets the correct repository.

**Branches**: `main` is matchbox 5 (Spring Boot 4, Spring Framework 7, Tomcat, org.hl7.fhir.core 7, HAPI FHIR 9 from
Maven Central) and the only development branch, all PRs target it. matchbox 4.x (Spring Boot 3, org.hl7.fhir.core 6)
ended with 4.1.21 (tag `v4.1.21`), the former branch `matchbox_v5` was merged into `main`.

**Every PR must include an update to `docs/changelog.md`** — add a summary of the changes under the appropriate release version at the top of the file.

## Release Process

Use the `release` skill (`.claude/skills/release/SKILL.md`).

## Dependencies Management

### Major Dependencies

**Backend**:
- HAPI FHIR 9.0.0 - FHIR server framework
- HL7 FHIR Core 7.0.10 - Official validator
- Spring Boot 4.0.9 - Application framework
- Jackson 2.22.3 and 3.2.3 - JSON processing (Jackson 3 for Spring Boot 4)
- Hibernate ORM 7.2 - JPA/ORM
- LangChain4j 1.19.0 - AI/LLM integration

**Frontend**:
- Angular 22 - Web framework
- Angular Material 22 - UI components
- fhir-kit-client 2.0 - FHIR client
- FHIRPath.js 5.2 - FHIRPath evaluation
- Ace Editor 1.43 - Code editor

### Update Dependencies

```bash
# Backend
mvn versions:display-dependency-updates

# Frontend
npm outdated
```

## Troubleshooting

### Common Issues

**Issue**: Port 8080 already in use
```bash
# Solution: Change port
SERVER_PORT=8888 java -jar matchbox.jar
```

**Issue**: Out of memory errors
```bash
# Solution: Increase heap size
java -Xmx4096M -jar matchbox.jar
```

**Issue**: Frontend build fails
```bash
# Solution: Clear node_modules and reinstall
cd matchbox-frontend
rm -rf node_modules package-lock.json
npm install
npm run build
```

**Issue**: Database connection errors
```bash
# Solution: Check database is running and config is correct
# For H2, ensure database directory exists and is writable
mkdir -p database
```

### Logging

Enable debug logging:
```yaml
logging:
  level:
    ch.ahdis.matchbox: DEBUG
    ca.uhn.fhir: DEBUG
```

Or via environment variable:
```bash
LOGGING_LEVEL_CH_AHDIS_MATCHBOX=DEBUG
```

## Resources

- **GitHub Repository**: https://github.com/ahdis/matchbox
- **Documentation**: https://ahdis.github.io/matchbox/
- **Docker Images**: https://github.com/ahdis/matchbox/pkgs/container/matchbox
- **Maven Central**: https://central.sonatype.com/artifact/ch.ahdis/matchbox-engine
- **FHIR Specification**: https://hl7.org/fhir/
- **HAPI FHIR**: https://hapifhir.io/

## Support & Contributing

- **Issues**: https://github.com/ahdis/matchbox/issues
- **Discussions**: https://github.com/ahdis/matchbox/discussions
- **Contributing Guide**: See `matchbox-frontend/CONTRIBUTING.md`

## License

Apache License 2.0
