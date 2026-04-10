# Implementation Plan: Social Graph Mapping (SGM)

**Branch**: `001-social-graph-mapping` | **Date**: 2026-04-10 | **Spec**: [spec.md](../spec.md)
**Input**: Feature specification from `/specs/001-social-graph-mapping/spec.md`

## Summary

Build a centralized orchestration service (SGM) that manages the generation, persistence, and retrieval of unique sharing keys for non-affiliate users. The service provides a 1:1 immutable mapping between UUID-based user identifiers and opaque, URL-safe sharing keys (Base62 encoded) to enable social attribution tracking across PDP, UGC, Profile, and Collection share surfaces.

**Technical Approach**: Java/Spring Boot microservice with PostgreSQL for persistence, Redis for distributed caching (sub-10ms retrieval), and Kafka for async key generation events. Platform-agnostic architecture with discriminator for APP/WEB/M-SITE.

## Technical Context

| Aspect | Decision |
|--------|----------|
| **Language/Version** | Java 21 LTS (Latest LTS with Virtual Threads, improved GC) |
| **Framework** | Spring Boot 3.2.x (LTS, WebFlux for reactive, native image support) |
| **Primary Dependencies** | Spring Data JPA, Spring Data Redis, Spring Kafka, Flyway, Micrometer |
| **Storage** | PostgreSQL 16 (Primary), Redis 7.x (Distributed Cache) |
| **Testing** | JUnit 5, Testcontainers, WireMock, Spring Boot Test |
| **Target Platform** | Kubernetes (Linux containers), AWS/GCP agnostic |
| **Project Type** | Microservice with REST API and Kafka consumers |
| **Performance Goals** | Sub-10ms key retrieval (P95), 1000 users/min backfill |
| **Constraints** | UUID-based identifiers, immutable keys, fail-safe behavior |
| **Scale/Scope** | 10 million users, cross-platform (APP/WEB/M-SITE) |

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | Status | Notes |
|-----------|--------|-------|
| Service Boundaries | ✅ PASS | SGM is a standalone service between Account Service and Client surfaces |
| Stateless Design | ✅ PASS | Service is stateless; state in PostgreSQL + Redis |
| Idempotency | ✅ PASS | Key generation is idempotent (FR-003) |
| Observability | ✅ PASS | Micrometer metrics, structured logging planned |
| Fail-Safe | ✅ PASS | Registry unavailability falls back to standard links |

## Project Structure

### Documentation (this feature)

```text
specs/001-social-graph-mapping/
├── spec.md                   # Feature specification
├── plan/
│   ├── plan.md              # This file
│   ├── HLD.md               # High Level Design
│   ├── LLD.md               # Low Level Design
│   ├── research.md          # Technology research & decisions
│   ├── data-model.md        # Database schema & entities
│   ├── quickstart.md        # Developer onboarding
│   └── contracts/           # API contracts
│       ├── key-generation-api.yaml
│       └── key-retrieval-api.yaml
└── checklists/
    └── requirements.md      # Spec quality checklist
```

### Source Code (repository root)

```text
sgm-service/
├── src/
│   ├── main/
│   │   ├── java/com/myntra/sgm/
│   │   │   ├── SgmServiceApplication.java
│   │   │   ├── config/          # App, Redis, Kafka, DB configs
│   │   │   ├── controller/      # REST controllers
│   │   │   ├── service/         # Business logic
│   │   │   ├── repository/      # Data access layer
│   │   │   ├── model/           # Entities, DTOs
│   │   │   ├── kafka/           # Consumers/producers
│   │   │   ├── cache/           # Redis caching layer
│   │   │   └── exception/       # Error handling
│   │   └── resources/
│   │       ├── application.yml
│   │       ├── db/migration/    # Flyway scripts
│   │       └── logback.xml
│   └── test/
│       ├── java/...             # Unit & integration tests
│       └── resources/           # Test data
├── Dockerfile
├── pom.xml
└── k8s/                         # Kubernetes manifests
    ├── deployment.yaml
    ├── service.yaml
    ├── configmap.yaml
    └── hpa.yaml
```

**Structure Decision**: Standard Spring Boot microservice structure with clear separation of concerns. Reactive stack (WebFlux) chosen for efficient resource utilization during high-concurrency key retrieval.

## Complexity Tracking

> No constitution violations identified. All design decisions align with principles.

## Design Artifacts

| Artifact | Path | Description |
|----------|------|-------------|
| **HLD** | [HLD.md](./HLD.md) | High-Level Design with architecture, component diagrams, DB comparisons |
| **LLD** | [LLD.md](./LLD.md) | Low-Level Design with UML diagrams, sequence flows, detailed schema |
| **Research** | [research.md](./research.md) | Technology decisions, LTS considerations, trade-offs |
| **Data Model** | [data-model.md](./data-model.md) | Database schema, table definitions, indexes |
| **API Contracts** | [contracts/](./contracts/) | OpenAPI specifications |
| **Quickstart** | [quickstart.md](./quickstart.md) | Developer setup guide |

---

**Next Steps**: Run `/speckit.tasks` to generate implementation tasks based on this plan.
