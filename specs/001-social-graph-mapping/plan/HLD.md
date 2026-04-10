# High-Level Design (HLD): Social Graph Mapping (SGM)

**Document Version**: 1.0  
**Date**: 2026-04-10  
**Status**: Inception View  
**Author**: Architecture Team  
**Spec Reference**: [spec.md](../spec.md)

---

## 1. Introduction

### 1.1 Purpose

The Social Graph Mapping (SGM) service provides a centralized mechanism for generating, storing, and retrieving unique sharing keys for non-affiliate users. These keys enable proper social attribution tracking when users share products, posts, profiles, and collections across the Myntra ecosystem.

**Business Value**:
- Enable accurate attribution for organic social sharing
- Support cross-platform tracking (APP, WEB, M-SITE)
- Maintain immutable historical attribution records
- Provide sub-10ms key retrieval for optimal UX

### 1.2 Scope

**In Scope**:
- Sharing key generation for new users (real-time)
- Backfill for existing users (10M users)
- Key retrieval API for client applications
- Distributed caching for performance
- Platform-type tracking (APP, WEB, M-SITE)
- Fail-safe behavior during outages

**Out of Scope**:
- Affiliate user tracking (separate system)
- Share link generation (client-side responsibility)
- Analytics/attribution processing (downstream consumers)
- User session management (Account Service)

### 1.3 System Boundaries

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                              SGM SERVICE                                     │
│  ┌──────────────┐    ┌──────────────┐    ┌──────────────┐                   │
│  │   REST API   │    │    Kafka     │    │   Backfill   │                   │
│  │   (Client)   │    │  Consumer    │    │    Job       │                   │
│  └──────┬───────┘    └──────┬───────┘    └──────┬───────┘                   │
│         │                   │                   │                          │
│  ┌──────▼───────┐    ┌──────▼───────┐    ┌──────▼───────┐                   │
│  │   Service    │◄──►│   Service    │◄──►│   Service    │                   │
│  │    Layer     │    │    Layer     │    │    Layer     │                   │
│  └──────┬───────┘    └──────┬───────┘    └──────┬───────┘                   │
│         │                   │                   │                          │
│  ┌──────▼───────────────────▼───────────────────▼───────┐                   │
│  │              Repository + Cache Layer               │                   │
│  └────────────────────┬────────────────────────────────┘                   │
└───────────────────────┼───────────────────────────────────────────────────┘
                        │
        ┌───────────────┼───────────────┐
        │               │               │
   ┌────▼────┐    ┌────▼────┐    ┌────▼────┐
   │PostgreSQL│    │  Redis  │    │  Kafka  │
   └─────────┘    └─────────┘    └─────────┘
```

**External Systems**:
- **Account Service**: Triggers key generation on user registration (Kafka)
- **Client Applications**: Retrieve keys via REST API (APP, WEB, M-SITE)
- **Downstream Analytics**: Consume sharing events (future)

### 1.4 Definitions

| Term | Definition |
|------|------------|
| **uidx** | User identifier (UUID) - internal unique identifier |
| **sharing_key** | Opaque, URL-safe string (Base62) for social attribution |
| **platform_type** | Discriminator: APP, WEB, or M-SITE |
| **Backfill** | One-time batch process for existing users |
| **SGM** | Social Graph Mapping service |
| **RTO** | Recovery Time Objective |
| **RPO** | Recovery Point Objective |

---

## 2. Requirements

### 2.1 Functional Requirements

| ID | Requirement | Priority |
|----|-------------|----------|
| FR-001 | Generate unique, opaque, URL-safe sharing_key per user | P0 |
| FR-002 | Maintain 1:1 immutable mapping between UUID and sharing_key | P0 |
| FR-003 | Support idempotent key generation | P0 |
| FR-004 | Backfill with checkpoint-based resumption | P0 |
| FR-005 | Real-time key generation on user registration | P0 |
| FR-006 | Expose key retrieval API | P0 |
| FR-007 | Support platform_type discriminator | P1 |
| FR-008 | Prevent uidx enumeration (Base62 encoding) | P0 |

### 2.2 Non-Functional Requirements

#### Scale

| Metric | Target | Notes |
|--------|--------|-------|
| **Total Users** | 10 million | Existing users for backfill |
| **New Users/Day** | ~50,000 | Estimated peak registration |
| **Key Retrieval RPS** | 5,000 | Peak share sheet opens |
| **Backfill Rate** | 1,000 users/min | ~7 days for 10M users |
| **Key Retrieval Latency** | <10ms (P95) | Distributed cache required |
| **Data Growth** | ~500MB/year | UUID + Base62 keys minimal storage |

#### Data Requirements

| Aspect | Requirement |
|--------|-------------|
| **Consistency** | Strong consistency for key uniqueness; eventual consistency acceptable for cache |
| **Availability** | 99.9% uptime; fail-safe allows sharing without key |
| **Archival** | No archival needed; immutable keys required indefinitely |
| **Durability** | All keys must be durable; no data loss acceptable |

#### BCP and DR

| Metric | Target | Notes |
|--------|--------|-------|
| **RTO** | 15 minutes | Time to restore service |
| **RPO** | 0 minutes | No data loss; synchronous replication |
| **Failover** | Automatic | Kubernetes + DB replication |

---

## 3. Research on Existing Solutions

### 3.1 Options Evaluated

#### Option 1: Extend Account Service

| Aspect | Assessment |
|--------|------------|
| **Pros** | No new service to manage; simpler deployment |
| **Cons** | Violates single responsibility; couples sharing logic to identity; harder to scale independently |
| **Decision** | ❌ **REJECTED** - Would create tight coupling and limit scalability |

#### Option 2: Standalone SGM Microservice (Selected)

| Aspect | Assessment |
|--------|------------|
| **Pros** | Independent scaling; clear boundaries; reusable across platforms; isolated failure domain |
| **Cons** | Additional operational complexity; network hop for key retrieval |
| **Decision** | ✅ **ACCEPTED** - Clean separation of concerns; aligns with microservices principles |

#### Option 3: Serverless (AWS Lambda / GCP Functions)

| Aspect | Assessment |
|--------|------------|
| **Pros** | No infrastructure management; auto-scaling; pay-per-use |
| **Cons** | Cold start latency risk; vendor lock-in; complex state management for backfill |
| **Decision** | ❌ **REJECTED** - Cold start could violate <10ms requirement; backfill needs long-running process |

---

## 4. High-Level Design

### 4.1 Design Goals

1. **Immutability**: Once assigned, sharing_keys cannot change or be reassigned
2. **Performance**: Sub-10ms key retrieval via distributed caching
3. **Scalability**: Handle 10M users with horizontal scaling
4. **Resilience**: Fail-safe behavior allows sharing to continue during outages
5. **Extensibility**: Platform-agnostic with discriminator for future variants
6. **Idempotency**: Repeat requests produce same result without side effects

### 4.2 Assumptions

1. Account Service can reliably emit Kafka events on user registration
2. UUID format is standard (128-bit, RFC 4122)
3. Client applications handle missing keys gracefully (fail-safe)
4. Network latency between SGM and Redis is <2ms
5. PostgreSQL primary can handle write load (mostly during backfill)

### 4.3 Constraints

1. **UUID Format**: Must support 128-bit UUIDs (not int64)
2. **URL-Safe Keys**: sharing_key must be Base62 (A-Z, a-z, 0-9)
3. **Immutability**: No updates allowed to sharing_key_registry
4. **LTS Versions**: All tech choices must use LTS versions

### 4.4 Component Diagram

```
┌─────────────────────────────────────────────────────────────────────────┐
│                           EXTERNAL SYSTEMS                               │
│  ┌──────────────┐      ┌──────────────┐      ┌──────────────┐        │
│  │   Account    │      │    Client    │      │   Analytics    │        │
│  │   Service    │      │ Applications │      │   (Future)     │        │
│  └──────┬───────┘      └──────┬───────┘      └──────────────┘        │
│         │                     │                                        │
│         │ Kafka               │ REST API                               │
└─────────┼─────────────────────┼────────────────────────────────────────┘
          │                     │
          ▼                     ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                           SGM SERVICE                                    │
│                                                                          │
│  ┌──────────────────────────────────────────────────────────────────┐   │
│  │                    API Gateway / Load Balancer                    │   │
│  └─────────────────────────────┬────────────────────────────────────┘   │
│                                  │                                      │
│  ┌───────────────────────────────▼──────────────────────────────────┐  │
│  │                      SGM Application                             │  │
│  │  ┌──────────────┐  ┌──────────────┐  ┌──────────────┐           │  │
│  │  │    Key       │  │    Key       │  │   Backfill    │           │  │
│  │  │  Generation  │  │  Retrieval   │  │    Service    │           │  │
│  │  │   Service    │  │   Service    │  │               │           │  │
│  │  └──────┬───────┘  └──────┬───────┘  └──────┬───────┘           │  │
│  │         │                  │                  │                  │  │
│  │  ┌──────▼──────────────────▼──────────────────▼───────┐         │  │
│  │  │              Repository Layer                       │         │  │
│  │  │  ┌──────────────┐      ┌──────────────────────┐  │         │  │
│  │  │  │  KeyRegistry   │      │   Cache Manager      │  │         │  │
│  │  │  │   Repository   │◄────►│   (Redis)            │  │         │  │
│  │  │  └──────────────┘      └──────────────────────┘  │         │  │
│  │  └─────────────────────────────────────────────────────┘         │  │
│  └──────────────────────────────────────────────────────────────────┘  │
│                                  │                                      │
│  ┌───────────────────────────────▼──────────────────────────────────┐  │
│  │                    Kafka Consumer                                 │  │
│  │              (User Registration Events)                          │  │
│  └─────────────────────────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────────────────────┘
           │                           │
           ▼                           ▼
    ┌──────────────┐           ┌──────────────┐
    │  PostgreSQL  │           │    Redis     │
    │    16 LTS    │           │   7.x Cluster│
    └──────────────┘           └──────────────┘
```

### 4.5 Components

#### 4.5.1 Component: Key Generation Service

**Responsibilities**:
- Generate unique Base62 sharing_keys
- Ensure 1:1 UUID-to-key mapping
- Persist to PostgreSQL with idempotency
- Cache in Redis

**Exploration**:
- **Library**: Not suitable - needs persistent state
- **Platform**: Not suitable - single tenant only
- **Microservice**: ✅ Selected - fits multi-tenant, scalable architecture

**Interfaces**:
- `POST /api/v1/keys/generate` - Manual trigger (admin)
- Kafka Consumer: `user.registration.completed` topic

**Database Choice**:
| Database | Pros | Cons | Decision |
|----------|------|------|----------|
| PostgreSQL | ACID, UUID support, mature | Write throughput limits | ✅ Primary |
| MongoDB | Flexible schema, sharding | Eventual consistency risk | ❌ Too complex |
| Cassandra | High write throughput | Complexity, consistency | ❌ Overkill |

#### 4.5.2 Component: Key Retrieval Service

**Responsibilities**:
- Retrieve sharing_key by UUID
- Cache-first strategy (Redis)
- Fall-through to PostgreSQL
- Sub-10ms latency guarantee

**Tech Decisions**:
| Technology | LTS Status | Pros | Cons |
|------------|------------|------|------|
| Redis 7.x | ✅ LTS | Sub-millisecond latency, mature | Memory cost | ✅ Selected |
| Memcached | ✅ Stable | Simple, fast | No persistence, less features | ❌ Missing features |
| Hazelcast | ✅ Stable | Distributed, in-memory | Complex setup | ❌ Overkill |

**Caching Strategy**:
- **Cache-Aside**: Application manages cache/DB
- **TTL**: 24 hours with background refresh
- **Eviction**: LRU when memory full

#### 4.5.3 Component: Backfill Service

**Responsibilities**:
- Process existing users (10M)
- Checkpoint-based resumption
- 1,000 users/minute rate
- Idempotent processing

**Architecture**:
- **Job Scheduler**: Kubernetes CronJob or dedicated pod
- **Checkpoint Storage**: PostgreSQL (backfill_progress table)
- **Rate Limiting**: Token bucket algorithm
- **Parallelism**: Configurable worker threads

---

## 5. Technology Stack Summary

| Layer | Technology | Version | LTS Until | Rationale |
|-------|------------|---------|-----------|-----------|
| **Language** | Java | 21 LTS | 2031 | Virtual Threads, improved GC |
| **Framework** | Spring Boot | 3.2.x | 2026+ | Mature, reactive support |
| **Web** | Spring WebFlux | 3.2.x | - | Non-blocking I/O |
| **Data** | Spring Data JPA | 3.2.x | - | Repository pattern |
| **Cache** | Spring Data Redis | 3.2.x | - | Reactive Redis support |
| **Messaging** | Spring Kafka | 3.2.x | - | Kafka integration |
| **Database** | PostgreSQL | 16 | 2028 | ACID, UUID, mature |
| **Cache Store** | Redis | 7.x | 2027+ | Sub-ms latency |
| **Migration** | Flyway | 10.x | - | Schema versioning |
| **Monitoring** | Micrometer | 1.12.x | - | Metrics abstraction |
| **Testing** | JUnit 5 | 5.10.x | - | Standard testing |
| **Containers** | Testcontainers | 1.19.x | - | Integration testing |
| **Build** | Maven | 3.9.x | - | Standard build |
| **Platform** | Kubernetes | 1.28+ | - | Orchestration |

---

## 6. Roadmap and Phases

### Phase 1: Foundation (Week 1-2)
- [ ] Project setup (Spring Boot, dependencies)
- [ ] Database schema (Flyway migrations)
- [ ] Key generation service (UUID → Base62)
- [ ] Unit tests

### Phase 2: Core Features (Week 3-4)
- [ ] Key retrieval API with caching
- [ ] Kafka consumer integration
- [ ] Integration tests with Testcontainers
- [ ] API documentation (OpenAPI)

### Phase 3: Backfill (Week 5-6)
- [ ] Backfill service with checkpointing
- [ ] Rate limiting and monitoring
- [ ] Performance testing

### Phase 4: Production Readiness (Week 7-8)
- [ ] Kubernetes manifests
- [ ] Observability (metrics, logging)
- [ ] BCP/DR testing
- [ ] Load testing (10M users simulation)

---

## 7. Review Feedback

| Feedback | Status | Notes |
|----------|--------|-------|
| | | Pending review |
