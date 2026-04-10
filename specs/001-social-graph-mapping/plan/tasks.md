# Tasks: Social Graph Mapping (SGM)

**Input**: Design documents from `/specs/001-social-graph-mapping/`
**Prerequisites**: plan.md, spec.md, data-model.md, contracts/

**Goal**: Small, focused tasks - each API endpoint is a single task for reviewable PRs

---

## Phase 1: Setup (Project Infrastructure)

**Purpose**: Project initialization and basic structure

- [x] T001 Create `build.gradle` with Spring Boot 3.3.5, nebula.ospackage 9.1.1, jacoco
- [x] T002 Create Gradle wrapper files (`gradlew`, `gradlew.bat`, `gradle/wrapper/`)
- [x] T003 [P] Create `settings.gradle` with root project name `sgm-service`
- [x] T004 [P] Create `.gitignore` for Gradle, IntelliJ, logs

**Checkpoint**: Gradle build can be initialized (`./gradlew tasks` runs successfully)

---

## Phase 2: Foundational (Blocking Prerequisites - Myntra Platform)

**Purpose**: Myntra platform integration that MUST be complete before ANY user story

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

### Profile Configuration Structure

- [x] T005 Create `profiles/local/conf/application.yml` with Switch, Wixdbk, AuthNZ, Redis configs
- [x] T006 [P] Create `profiles/ci-debug/conf/application.yml`
- [x] T007 [P] Create `profiles/ci-prod/conf/application.yml`
- [x] T008 [P] Create `profiles/k8s-prod/conf/application.yml`
- [x] T009 [P] Create `profiles/docker/conf/application.yml`

### Database Schema (Flyway)

- [x] T010 Create `src/main/resources/db/migration/V1__create_sharing_key_registry.sql`
- [x] T011 [P] Create `src/main/resources/db/migration/V2__create_backfill_progress.sql`
- [x] T012 [P] Create `src/main/resources/db/migration/V3__create_registry_metadata.sql`

### Myntra Platform Integration Classes

- [x] T013 Create `src/main/java/com/myntra/sgm/config/SwitchConfig.java` - Switch client configuration
- [x] T014 Create `src/main/java/com/myntra/sgm/manager/SwitchManager.java` - Feature flag/config fetching
- [x] T015 Create `src/main/java/com/myntra/sgm/config/wixdbk/WixdbkCredentialProviderConfig.java` - Wixdbk integration
- [x] T016 Create `src/main/java/com/myntra/sgm/config/wixdbk/WixDbkConfigData.java` - Wixdbk config properties
- [x] T017 Create `src/main/java/com/myntra/sgm/config/authnz/AuthNZConfig.java` - AuthNZ library config
- [x] T018 Create `src/main/java/com/myntra/sgm/config/authnz/AuthNZConfigData.java` - AuthNZ properties
- [x] T019 Create `src/main/java/com/myntra/sgm/client/AuthNZImpl.java` - IAuthNZ implementation

### Resilience4j Circuit Breaker

- [x] T020 Create `src/main/java/com/myntra/sgm/resilience/CircuitBreakerConfigEntry.java` - Config DTO
- [x] T021 Create `src/main/java/com/myntra/sgm/resilience/CircuitBreakerConfigDetails.java` - Config details DTO
- [x] T022 Create `src/main/java/com/myntra/sgm/resilience/CircuitBreakerManager.java` - CB manager with Switch refresh

### Resilience4j Rate Limiting

- [x] T023 Create `src/main/java/com/myntra/sgm/manager/RateLimitManager.java` - Rate limit checking
- [x] T024 Create `src/main/java/com/myntra/sgm/config/RateLimiterConfigs.java` - Rate limit config DTO
- [x] T025 Create `src/main/java/com/myntra/sgm/interceptor/RateLimitInterceptor.java` - WebFlux rate limit interceptor

### Health Check Endpoint

- [x] T026 Create `src/main/java/com/myntra/sgm/controller/HealthCheck.java` - /health/check, /health/bringInLB, /health/bringOutOfLB

### Docker/Startup Scripts

- [x] T027 Create `profiles/docker/init/startup.sh` - Calls /health/bringInLB after service start
- [x] T028 [P] Create `profiles/docker/init/shutdown.sh` - Calls /health/bringOutOfLB before shutdown

**Checkpoint**: Foundation ready - can build project, all Myntra platform integrations configured

---

## Phase 3: User Story 1 - New User Registration with Sharing Key (Priority: P1) 🎯 MVP

**Goal**: Enable automatic sharing key generation when new users register via Account Service trigger

**Independent Test**: Register a new test user via API, verify 201 response with sharing_key returned

### Domain Models

- [ ] T029 [P] Create `src/main/java/com/myntra/sgm/model/SharingKeyRegistry.java` - JPA entity for sharing_key_registry table
- [ ] T030 [P] Create `src/main/java/com/myntra/sgm/model/PlatformType.java` - Enum (APP, WEB, M-SITE)
- [ ] T031 [P] Create `src/main/java/com/myntra/sgm/model/dto/KeyGenerationRequest.java` - DTO for POST /keys
- [ ] T032 [P] Create `src/main/java/com/myntra/sgm/model/dto/KeyGenerationResponse.java` - DTO for key generation response

### Repository Layer

- [ ] T033 Create `src/main/java/com/myntra/sgm/repository/SharingKeyRepository.java` - Spring Data JPA repository
- [ ] T034 Create `src/main/java/com/myntra/sgm/repository/SharingKeyCustomRepository.java` - Custom query interface
- [ ] T035 Create `src/main/java/com/myntra/sgm/repository/SharingKeyCustomRepositoryImpl.java` - Native query implementations

### Service Layer

- [ ] T036 Create `src/main/java/com/myntra/sgm/service/SharingKeyGenerator.java` - Base62 key generation logic
- [ ] T037 Create `src/main/java/com/myntra/sgm/service/SharingKeyService.java` - Idempotent key generation service

### API 1: POST /keys (Single Key Generation)

- [ ] T038 Create `src/main/java/com/myntra/sgm/controller/KeyGenerationController.java` - Controller class
- [ ] T039 Implement POST `/api/v1/keys` endpoint in KeyGenerationController - Single key generation
- [ ] T040 Add request validation (UUID format, platform_type enum) in KeyGenerationController
- [ ] T041 Add error handling (400 for invalid input, 409 for collision) in KeyGenerationController
- [ ] T042 Add response headers (X-Request-ID) in KeyGenerationController

### Kafka Consumer (Account Service Integration)

- [ ] T043 Create `src/main/java/com/myntra/sgm/kafka/UserRegistrationConsumer.java` - Kafka listener
- [ ] T044 Implement `listenUserRegistration()` method - Consumes user registration events
- [ ] T045 Add Kafka consumer configuration in `application.yml`

**Checkpoint**: User Story 1 complete - can generate sharing keys via HTTP API and Kafka

---

## Phase 4: User Story 2 - Existing User Backfill (Priority: P1)

**Goal**: Generate keys for all existing users (~10M) via batch process with checkpoint resumption

**Independent Test**: Run backfill API with batch_size=100, verify keys created and checkpoint saved

### Domain Models

- [ ] T046 [P] Create `src/main/java/com/myntra/sgm/model/BackfillProgress.java` - JPA entity for backfill_progress table
- [ ] T047 [P] Create `src/main/java/com/myntra/sgm/model/dto/BatchGenerationRequest.java` - DTO for batch request
- [ ] T048 [P] Create `src/main/java/com/myntra/sgm/model/dto/BatchGenerationResponse.java` - DTO for batch response
- [ ] T049 [P] Create `src/main/java/com/myntra/sgm/model/dto/BackfillRequest.java` - DTO for backfill trigger
- [ ] T050 [P] Create `src/main/java/com/myntra/sgm/model/dto/BackfillResponse.java` - DTO for backfill status
- [ ] T051 [P] Create `src/main/java/com/myntra/sgm/model/dto/BackfillStatusResponse.java` - DTO for status query

### Repository Layer

- [ ] T052 Create `src/main/java/com/myntra/sgm/repository/BackfillProgressRepository.java` - JPA repository

### Service Layer

- [ ] T053 Create `src/main/java/com/myntra/sgm/service/BackfillService.java` - Backfill orchestration service
- [ ] T054 Implement `startBackfill()` method in BackfillService - Initiates new backfill job
- [ ] T055 Implement `resumeBackfill()` method in BackfillService - Resumes from checkpoint
- [ ] T056 Implement `saveCheckpoint()` method in BackfillService - Periodic progress save
- [ ] T057 Implement `getBackfillStatus()` method in BackfillService - Status query

### API 2: POST /keys/batch (Batch Generation)

- [ ] T058 Add POST `/api/v1/keys/batch` endpoint in KeyGenerationController - Batch key generation
- [ ] T059 Add batch validation (max 1000 users) in KeyGenerationController
- [ ] T060 Add batch response stats in KeyGenerationController - created/existing/failed counts

### API 3: POST /admin/backfill (Trigger Backfill)

- [ ] T061 Create `src/main/java/com/myntra/sgm/controller/BackfillAdminController.java` - Admin controller
- [ ] T062 Implement POST `/api/v1/admin/backfill` endpoint in BackfillAdminController - Trigger/resume backfill
- [ ] T063 Implement request validation (batch_size limits) in BackfillAdminController

### API 4: GET /admin/backfill (Backfill Status)

- [ ] T064 Implement GET `/api/v1/admin/backfill` endpoint in BackfillAdminController - Query backfill status
- [ ] T065 Add query parameter handling (job_name) in BackfillAdminController

**Checkpoint**: User Story 2 complete - can run batch backfill with checkpointing

---

## Phase 5: User Story 3 - Client-Side Key Retrieval (Priority: P1)

**Goal**: Enable fast (<10ms) key retrieval for share sheet integration

**Independent Test**: Query GET /keys/{uidx} and verify <10ms response with cache headers

### Domain Models

- [ ] T066 [P] Create `src/main/java/com/myntra/sgm/model/dto/SharingKeyResponse.java` - DTO for key retrieval
- [ ] T067 [P] Create `src/main/java/com/myntra/sgm/model/dto/BatchKeyRequest.java` - DTO for batch retrieval
- [ ] T068 [P] Create `src/main/java/com/myntra/sgm/model/dto/BatchKeyResponse.java` - DTO for batch retrieval response

### Cache Layer

- [ ] T069 Create `src/main/java/com/myntra/sgm/config/RedisConfig.java` - Redis connection configuration
- [ ] T070 Create `src/main/java/com/myntra/sgm/cache/SharingKeyCache.java` - Cache abstraction interface
- [ ] T071 Create `src/main/java/com/myntra/sgm/cache/SharingKeyRedisCache.java` - Redis implementation

### Service Layer

- [ ] T072 Create `src/main/java/com/myntra/sgm/service/KeyRetrievalService.java` - Retrieval service with cache fallback
- [ ] T073 Implement `getKeyFromCache()` method in KeyRetrievalService - Redis lookup
- [ ] T074 Implement `getKeyFromDatabase()` method in KeyRetrievalService - DB fallback
- [ ] T075 Implement cache warming logic in KeyRetrievalService - Populate cache on miss

### API 5: GET /keys/{uidx} (Single Key Retrieval)

- [ ] T076 Create `src/main/java/com/myntra/sgm/controller/KeyRetrievalController.java` - Controller class
- [ ] T077 Implement GET `/api/v1/keys/{uidx}` endpoint in KeyRetrievalController - Single key retrieval
- [ ] T078 Add response headers (X-Cache-Status: HIT/MISS, X-Response-Time) in KeyRetrievalController
- [ ] T079 Add error handling (404 for not found, 503 for fail-safe) in KeyRetrievalController
- [ ] T080 Add rate limiting integration in KeyRetrievalController

### API 6: POST /keys/batch (Batch Retrieval)

- [ ] T081 Implement POST `/api/v1/keys/batch` endpoint in KeyRetrievalController - Batch key retrieval
- [ ] T082 Add batch validation (max 100 uidxs) in KeyRetrievalController
- [ ] T083 Add cache hit rate calculation in KeyRetrievalController - Response metric

**Checkpoint**: User Story 3 complete - can retrieve keys with sub-10ms latency

---

## Phase 6: User Story 4 - Multi-Platform Support (Priority: P2)

**Goal**: Support APP/WEB/M-SITE platform discrimination

**Independent Test**: Generate keys for same user on different platforms, verify platform_type stored correctly

### Platform Integration

- [ ] T084 [P] Create `src/main/java/com/myntra/sgm/interceptor/PlatformTypeInterceptor.java` - Extract X-Platform-Type header
- [ ] T085 [P] Create `src/main/java/com/myntra/sgm/config/WebConfig.java` - Register platform interceptor

### Platform-Specific Logic

- [ ] T086 Update `SharingKeyService.generateKey()` to accept and store platform_type
- [ ] T087 Update `KeyRetrievalService` to include platform_type in response
- [ ] T088 Update `SharingKeyRedisCache` to cache platform_type metadata

**Checkpoint**: User Story 4 complete - platform discrimination works across all APIs

---

## Phase 7: Cross-Cutting Concerns (Error Handling, Observability)

**Purpose**: Improvements that affect multiple user stories

### Exception Handling

- [ ] T089 [P] Create `src/main/java/com/myntra/sgm/exception/SharingKeyException.java` - Base exception
- [ ] T090 [P] Create `src/main/java/com/myntra/sgm/exception/KeyNotFoundException.java` - 404 cases
- [ ] T091 [P] Create `src/main/java/com/myntra/sgm/exception/KeyCollisionException.java` - 409 cases
- [ ] T092 [P] Create `src/main/java/com/myntra/sgm/exception/InvalidRequestException.java` - 400 cases
- [ ] T093 [P] Create `src/main/java/com/myntra/sgm/exception/RateLimitExceededException.java` - 429 cases
- [ ] T094 Create `src/main/java/com/myntra/sgm/exception/GlobalExceptionHandler.java` - @ControllerAdvice

### Monitoring & Metrics

- [ ] T095 Create `src/main/java/com/myntra/sgm/config/MetricsConfig.java` - Micrometer configuration
- [ ] T096 Add key generation metrics (counter) in SharingKeyService
- [ ] T097 Add key retrieval latency histogram in KeyRetrievalService
- [ ] T098 Add cache hit/miss metrics in SharingKeyRedisCache
- [ ] T099 Add backfill progress metrics in BackfillService

### Logging

- [ ] T100 Create `src/main/resources/logback-spring.xml` - Logging configuration
- [ ] T101 Add structured logging (MDC) in controllers for request tracing
- [ ] T102 Add Kafka consumer logging in UserRegistrationConsumer

**Checkpoint**: All cross-cutting concerns complete - proper errors, metrics, and logging

---

## Dependencies & Execution Order

### Phase Dependencies

| Phase | Depends On | Can Start When |
|-------|-----------|----------------|
| Phase 1 (Setup) | - | Immediately |
| Phase 2 (Foundational) | Phase 1 | Gradle build works |
| Phase 3 (US1) | Phase 2 | All platform integrations ready |
| Phase 4 (US2) | Phase 3 | US1 APIs complete (reuses service layer) |
| Phase 5 (US3) | Phase 3 | US1 APIs complete (reuses repository layer) |
| Phase 6 (US4) | Phase 3,4,5 | All US APIs complete |
| Phase 7 (Cross-Cutting) | Phase 3,4,5 | Core APIs complete |

### PR Groupings (Small, Reviewable)

**PR 1**: Phase 1 - Project Setup (T001-T004)
**PR 2**: Phase 2 - Myntra Platform Configs (T005-T028)
**PR 3**: Phase 3 - US1 Domain & Repository (T029-T035)
**PR 4**: Phase 3 - US1 Service Layer (T036-T037)
**PR 5**: Phase 3 - US1 API 1: POST /keys (T038-T042)
**PR 6**: Phase 3 - US1 Kafka Consumer (T043-T045)
**PR 7**: Phase 4 - US2 Domain & Repository (T046-T052)
**PR 8**: Phase 4 - US2 Service Layer (T053-T057)
**PR 9**: Phase 4 - US2 API 2: POST /keys/batch (T058-T060)
**PR 10**: Phase 4 - US2 API 3 & 4: /admin/backfill (T061-T065)
**PR 11**: Phase 5 - US3 Cache Layer (T069-T071)
**PR 12**: Phase 5 - US3 Service Layer (T072-T075)
**PR 13**: Phase 5 - US3 API 5: GET /keys/{uidx} (T076-T080)
**PR 14**: Phase 5 - US3 API 6: POST /keys/batch retrieval (T081-T083)
**PR 15**: Phase 6 - US4 Platform Support (T084-T088)
**PR 16**: Phase 7 - Exceptions (T089-T094)
**PR 17**: Phase 7 - Metrics & Logging (T095-T102)

### Parallel Opportunities

Within each PR, tasks marked [P] can be done in parallel:
- T029-T032 (Domain models) can be done in parallel
- T046-T051 (Backfill DTOs) can be done in parallel
- T066-T068 (Retrieval DTOs) can be done in parallel
- T089-T093 (Exception classes) can be done in parallel

---

## Implementation Strategy

### MVP First (User Story 1 Only)

1. **Week 1**: Complete PR 1-2 (Setup + Platform)
2. **Week 2**: Complete PR 3-6 (US1 - New User Registration)
3. **Deploy MVP**: Can generate keys for new users
4. **STOP and VALIDATE**: Test with Account Service integration

### Incremental Delivery

After MVP:
5. **Week 3**: PR 7-10 (US2 - Backfill for existing users)
6. **Week 4**: PR 11-14 (US3 - Fast key retrieval for clients)
7. **Week 5**: PR 15-17 (US4 + Cross-cutting concerns)
8. **Full Launch**: All user stories deployed

### Parallel Team Strategy

With 3 developers:
- **Developer A**: PR 1-2, then PR 3-6 (US1)
- **Developer B**: PR 7-10 (US2 - parallel with US1 service layer)
- **Developer C**: PR 11-14 (US3 - parallel, uses same repository)
- **All**: PR 15-17 (Cross-cutting - final integration)

---

## Summary

| Metric | Count |
|--------|-------|
| **Total Tasks** | 102 |
| **Phase 1 (Setup)** | 4 tasks |
| **Phase 2 (Foundational)** | 24 tasks |
| **Phase 3 (US1 - New User)** | 17 tasks |
| **Phase 4 (US2 - Backfill)** | 20 tasks |
| **Phase 5 (US3 - Retrieval)** | 18 tasks |
| **Phase 6 (US4 - Platform)** | 5 tasks |
| **Phase 7 (Cross-Cutting)** | 14 tasks |
| **API Endpoints** | 6 endpoints (each in separate tasks) |
| **PRs** | 17 reviewable PRs |

**Estimated Timeline**: 5 weeks with 2-3 developers

---

*Each API endpoint is broken into individual tasks for focused PRs. Tasks marked [P] can be done in parallel.*
