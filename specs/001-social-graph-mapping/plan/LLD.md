# Low-Level Design (LLD): Social Graph Mapping (SGM)

**Document Version**: 1.0  
**Date**: 2026-04-10  
**Status**: Inception View  
**Spec Reference**: [spec.md](../spec.md)  
**HLD Reference**: [HLD.md](./HLD.md)

---

## 1. Data Models (Class Diagrams)

### 1.1 Entity Relationship Diagram

```plantuml
@startuml
!define table(x) class x << (T,#FFAAAA) >>
!define primary_key(x) <u>x</u>
!define unique(x) #x#

skinparam class {
    BackgroundColor White
    ArrowColor Black
    BorderColor Black
}

table(sharing_key_registry) {
    primary_key(uidx): UUID
    unique(sharing_key): VARCHAR(22)
    platform_type: VARCHAR(10)
    created_at: TIMESTAMP
    version: BIGINT
}

table(registry_metadata) {
    primary_key(sharing_key): VARCHAR(22)
    is_active: BOOLEAN
    last_fetched_at: TIMESTAMP
    fetch_count: BIGINT
}

table(backfill_progress) {
    primary_key(id): BIGINT
    last_processed_uidx: UUID
    processed_count: BIGINT
    status: VARCHAR(20)
    started_at: TIMESTAMP
    completed_at: TIMESTAMP
    checkpoint_at: TIMESTAMP
}

sharing_key_registry "1" -- "1" registry_metadata : metadata >
@enduml
```

### 1.2 Domain Model Class Diagram

```plantuml
@startuml
skinparam class {
    BackgroundColor White
    ArrowColor Black
    BorderColor Black
}

class SharingKeyRegistry {
    - UUID uidx
    - String sharingKey
    - PlatformType platformType
    - Instant createdAt
    - Long version
    + generateKey(UUID uidx): String
    + isImmutable(): boolean
}

class RegistryMetadata {
    - String sharingKey
    - boolean isActive
    - Instant lastFetchedAt
    - Long fetchCount
    + recordFetch()
    + deactivate()
}

class BackfillProgress {
    - Long id
    - UUID lastProcessedUidx
    - Long processedCount
    - BackfillStatus status
    - Instant startedAt
    - Instant completedAt
    - Instant checkpointAt
    + updateCheckpoint(UUID uidx)
    + complete()
}

enum PlatformType {
    APP
    WEB
    M_SITE
}

enum BackfillStatus {
    IN_PROGRESS
    PAUSED
    COMPLETED
    FAILED
}

SharingKeyRegistry "1" --> "1" RegistryMetadata : has >
SharingKeyRegistry --> PlatformType : uses >
BackfillProgress --> BackfillStatus : has >
@enduml
```

---

## 2. Schema Design

### 2.1 PostgreSQL Schema

```sql
-- Table: sharing_key_registry
-- Purpose: Stores 1:1 mapping between UUID and sharing_key
CREATE TABLE sharing_key_registry (
    uidx UUID PRIMARY KEY,
    sharing_key VARCHAR(22) NOT NULL,
    platform_type VARCHAR(10) NOT NULL CHECK (platform_type IN ('APP', 'WEB', 'M-SITE')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 1,
    
    -- Constraints
    CONSTRAINT uk_sharing_key UNIQUE (sharing_key),
    CONSTRAINT chk_sharing_key_format CHECK (sharing_key ~ '^[A-Za-z0-9]+$'),
    CONSTRAINT chk_sharing_key_length CHECK (LENGTH(sharing_key) BETWEEN 10 AND 22)
);

-- Indexes for sharing_key_registry
CREATE INDEX idx_sharing_key_lookup ON sharing_key_registry(sharing_key);
CREATE INDEX idx_platform_type ON sharing_key_registry(platform_type);

-- Comments
COMMENT ON TABLE sharing_key_registry IS 'Primary registry for UUID to sharing_key mapping';
COMMENT ON COLUMN sharing_key_registry.uidx IS 'User identifier (UUID) - internal unique ID';
COMMENT ON COLUMN sharing_key_registry.sharing_key IS 'Opaque Base62 encoded sharing key (URL-safe)';
COMMENT ON COLUMN sharing_key_registry.platform_type IS 'Platform where key was generated: APP, WEB, M-SITE';

-- Table: registry_metadata
-- Purpose: Tracks usage metadata for each sharing_key
CREATE TABLE registry_metadata (
    sharing_key VARCHAR(22) PRIMARY KEY,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    last_fetched_at TIMESTAMP WITH TIME ZONE,
    fetch_count BIGINT NOT NULL DEFAULT 0,
    
    -- Foreign key to registry
    CONSTRAINT fk_metadata_registry 
        FOREIGN KEY (sharing_key) 
        REFERENCES sharing_key_registry(sharing_key)
        ON DELETE CASCADE
);

-- Indexes for registry_metadata
CREATE INDEX idx_metadata_active ON registry_metadata(is_active) WHERE is_active = TRUE;
CREATE INDEX idx_metadata_last_fetched ON registry_metadata(last_fetched_at);

COMMENT ON TABLE registry_metadata IS 'Usage metadata for sharing keys';

-- Table: backfill_progress
-- Purpose: Tracks backfill job progress for resumption
CREATE TABLE backfill_progress (
    id BIGSERIAL PRIMARY KEY,
    job_name VARCHAR(100) NOT NULL UNIQUE,
    last_processed_uidx UUID,
    processed_count BIGINT NOT NULL DEFAULT 0,
    total_count BIGINT,
    status VARCHAR(20) NOT NULL CHECK (status IN ('IN_PROGRESS', 'PAUSED', 'COMPLETED', 'FAILED')),
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE,
    checkpoint_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    error_message TEXT,
    
    -- Metadata
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Indexes for backfill_progress
CREATE INDEX idx_backfill_status ON backfill_progress(status);
CREATE INDEX idx_backfill_job_name ON backfill_progress(job_name);

COMMENT ON TABLE backfill_progress IS 'Checkpoint tracking for backfill job resumption';

-- Trigger for updated_at
CREATE OR REPLACE FUNCTION update_updated_at_column()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ language 'plpgsql';

CREATE TRIGGER update_backfill_progress_updated_at 
    BEFORE UPDATE ON backfill_progress 
    FOR EACH ROW 
    EXECUTE FUNCTION update_updated_at_column();
```

### 2.2 Redis Cache Schema

```
# Key Naming Convention
# Format: sgm:{entity}:{identifier}

# Sharing Key Cache
Key: sgm:key:{uidx}
Value: {sharing_key}
TTL: 86400 seconds (24 hours)
Example: sgm:key:550e8400-e29b-41d4-a716-446655440000 -> "aK9mP2vL7xZ"

# Reverse Lookup Cache (optional, for validation)
Key: sgm:uidx:{sharing_key}
Value: {uidx}
TTL: 86400 seconds (24 hours)
Example: sgm:uidx:aK9mP2vL7xZ -> "550e8400-e29b-41d4-a716-446655440000"

# Backfill Checkpoint Cache (for faster access)
Key: sgm:backfill:{job_name}:checkpoint
Value: {last_processed_uidx}:{processed_count}:{status}
TTL: No expiration (persistent during backfill)
Example: sgm:backfill:batch-001:checkpoint -> "550e8400...:15000:IN_PROGRESS"
```

---

## 3. Sequence Diagrams

### 3.1 New User Registration Flow

```plantuml
@startuml
actor "Account Service" as Account
participant "Kafka" as Kafka
participant "SGM Service\nKeyGeneration" as SGM
participant "PostgreSQL" as DB
participant "Redis" as Cache

Account -> Kafka: Publish Event
note right: Topic: user.registration.completed\nPayload: {uidx, platform_type, timestamp}

Kafka -> SGM: Consume Event
activate SGM

SGM -> SGM: Validate UUID format

SGM -> Cache: GET sgm:key:{uidx}
activate Cache
Cache --> SGM: MISS (null)
deactivate Cache

SGM -> DB: SELECT * FROM sharing_key_registry WHERE uidx = ?
activate DB
DB --> SGM: No record found
deactivate DB

SGM -> SGM: Generate Base62 Key
note right: Algorithm:\n1. Hash UUID\n2. Encode to Base62\n3. Ensure uniqueness

SGM -> DB: INSERT INTO sharing_key_registry
activate DB
DB --> SGM: Success
deactivate DB

SGM -> DB: INSERT INTO registry_metadata
activate DB
DB --> SGM: Success
deactivate DB

SGM -> Cache: SET sgm:key:{uidx} {sharing_key} EX 86400
activate Cache
Cache --> SGM: OK
deactivate Cache

SGM -> Kafka: Publish Event
note right: Topic: sharing.key.generated\nPayload: {uidx, sharing_key, status}

SGM --> Kafka: ACK
deactivate SGM
@enduml
```

### 3.2 Idempotent Key Generation (Duplicate Request)

```plantuml
@startuml
actor "Account Service" as Account
participant "Kafka" as Kafka
participant "SGM Service\nKeyGeneration" as SGM
participant "PostgreSQL" as DB
participant "Redis" as Cache

Account -> Kafka: Publish Event (Retry)
note right: Same user, duplicate event\ndue to network retry

Kafka -> SGM: Consume Event
activate SGM

SGM -> Cache: GET sgm:key:{uidx}
activate Cache
Cache --> SGM: HIT {sharing_key}
deactivate Cache

SGM -> SGM: Key already exists
note right: Idempotency:\nReturn existing key\nNo new generation

SGM -> DB: UPDATE registry_metadata
note right: Increment fetch_count\nUpdate last_fetched_at
deactivate SGM
@enduml
```

### 3.3 Client Key Retrieval Flow

```plantuml
@startuml
actor "Client App\n(APP/WEB/M-SITE)" as Client
participant "API Gateway" as Gateway
participant "SGM Service\nKeyRetrieval" as SGM
participant "Redis" as Cache
participant "PostgreSQL" as DB

Client -> Gateway: GET /api/v1/keys/{uidx}
note right: Headers:\nAuthorization: Bearer {token}\nX-Platform-Type: APP

Gateway -> Gateway: Validate JWT
Gateway -> SGM: Forward Request

activate SGM
SGM -> SGM: Extract uidx from path

SGM -> Cache: GET sgm:key:{uidx}
activate Cache
Cache --> SGM: HIT {sharing_key}
deactivate Cache

alt Cache Hit (< 2ms)
    SGM -> Cache: INCR sgm:fetch:{sharing_key}
    SGM --> Gateway: 200 OK
    note right: Response:\n{\n  "uidx": "550e8400...",\n  "sharing_key": "aK9mP2vL7xZ",\n  "platform_type": "APP",\n  "source": "cache"\n}
else Cache Miss
    SGM -> DB: SELECT sharing_key FROM sharing_key_registry WHERE uidx = ?
    activate DB
    DB --> SGM: {sharing_key} or null
    deactivate DB
    
    alt Record Found
        SGM -> Cache: SET sgm:key:{uidx} {sharing_key} EX 86400
        SGM --> Gateway: 200 OK
    else Record Not Found
        SGM --> Gateway: 404 Not Found
        note right: New user not yet\nprocessed by backfill
    end
end

deactivate SGM

Gateway --> Client: HTTP Response

Client -> Client: Append sharing_key to utm_campaign
note right: Share Link:\n?utm_campaign=share_{sharing_key}
@enduml
```

### 3.4 Backfill Process with Checkpoint

```plantuml
@startuml
participant "Backfill Job\nScheduler" as Scheduler
participant "Backfill Service" as Backfill
participant "Account Service\n(Read Replica)" as AccountDB
participant "PostgreSQL" as SGMDB
participant "Redis" as Cache

Scheduler -> Backfill: Trigger Job
activate Backfill

Backfill -> SGMDB: SELECT * FROM backfill_progress WHERE job_name = 'initial-backfill'
activate SGMDB
SGMDB --> Backfill: {last_processed_uidx, processed_count, status}
deactivate SGMDB

alt Existing Checkpoint
    Backfill -> Backfill: Resume from checkpoint
    note right: Continue from\nlast_processed_uidx
else New Job
    Backfill -> AccountDB: SELECT COUNT(*) FROM users
    activate AccountDB
    AccountDB --> Backfill: 10,000,000 users
    deactivate AccountDB
    
    Backfill -> SGMDB: INSERT backfill_progress
    note right: status: IN_PROGRESS\nprocessed_count: 0
end

loop Until all users processed (Rate: 1000/min)
    Backfill -> AccountDB: SELECT uidx, platform_type FROM users WHERE uidx > ? ORDER BY uidx LIMIT 100
    activate AccountDB
    AccountDB --> Backfill: Batch of 100 users
    deactivate AccountDB
    
    Backfill -> Backfill: Process batch
    note right: For each user:\n1. Check if key exists\n2. Generate if missing\n3. Persist to SGMDB\n4. Cache in Redis
    
    Backfill -> SGMDB: Batch INSERT sharing_key_registry (ON CONFLICT DO NOTHING)
    Backfill -> SGMDB: Batch INSERT registry_metadata
    Backfill -> Cache: Pipeline SET commands
    
    Backfill -> SGMDB: UPDATE backfill_progress
    note right: Update:\n- last_processed_uidx\n- processed_count\n- checkpoint_at
    
    Backfill -> Backfill: Rate limit check
    note right: Sleep if > 1000/min
end

Backfill -> SGMDB: UPDATE backfill_progress SET status = 'COMPLETED'
Backfill -> Cache: DEL sgm:backfill:checkpoint

deactivate Backfill
@enduml
```

### 3.5 Fail-Safe Behavior (Registry Unavailable)

```plantuml
@startuml
actor "Client App" as Client
participant "API Gateway" as Gateway
participant "SGM Service" as SGM
participant "Circuit Breaker" as CB
participant "Redis" as Cache
participant "PostgreSQL" as DB

trigger FailureScenario

Client -> Gateway: GET /api/v1/keys/{uidx}
Gateway -> SGM: Forward

activate SGM
SGM -> CB: Check state
activate CB
CB --> SGM: OPEN (DB unavailable)
deactivate CB

SGM -> SGM: Fail-safe triggered
note right: Registry unavailable:\nReturn 503 with fallback header

SGM --> Gateway: 503 Service Unavailable
note right: Headers:\nX-Fallback-Mode: true\nX-Retry-After: 5

deactivate SGM

Gateway --> Client: 503 Response

Client -> Client: Proceed without sharing_key
note right: Client Behavior:\nGenerate standard share link\nwithout utm_campaign key\nSharing UX continues normally

SGM -> SGM: Background health check
note right: Continuously check\nDB connectivity

alt DB Recovers
    SGM -> CB: Transition to CLOSED
    note right: Resume normal\noperations
end
@enduml
```

---

## 4. External Interfaces / APIs

### 4.1 OpenAPI Specification: Key Retrieval API

```yaml
openapi: 3.0.0
info:
  title: SGM Key Retrieval API
  version: 1.0.0
  description: API for retrieving sharing keys for authenticated users

servers:
  - url: https://sgm.myntra.com/api/v1

paths:
  /keys/{uidx}:
    get:
      summary: Retrieve sharing key for user
      description: Returns the sharing_key associated with the given uidx. Cached for performance.
      parameters:
        - name: uidx
          in: path
          required: true
          schema:
            type: string
            format: uuid
          description: User identifier (UUID)
        - name: X-Platform-Type
          in: header
          required: true
          schema:
            type: string
            enum: [APP, WEB, M-SITE]
          description: Platform requesting the key
        - name: X-Request-ID
          in: header
          required: false
          schema:
            type: string
          description: Request tracing ID
      responses:
        '200':
          description: Sharing key found
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/SharingKeyResponse'
              example:
                uidx: "550e8400-e29b-41d4-a716-446655440000"
                sharing_key: "aK9mP2vL7xZ"
                platform_type: "APP"
                created_at: "2026-04-10T12:00:00Z"
                source: "cache"
        '404':
          description: Sharing key not found (user not yet processed)
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/ErrorResponse'
        '503':
          description: Service unavailable (fail-safe mode)
          headers:
            X-Fallback-Mode:
              schema:
                type: boolean
              description: Indicates fail-safe mode is active
            X-Retry-After:
              schema:
                type: integer
              description: Seconds before retry
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/ErrorResponse'

components:
  schemas:
    SharingKeyResponse:
      type: object
      properties:
        uidx:
          type: string
          format: uuid
        sharing_key:
          type: string
          pattern: '^[A-Za-z0-9]{10,22}$'
        platform_type:
          type: string
          enum: [APP, WEB, M-SITE]
        created_at:
          type: string
          format: date-time
        source:
          type: string
          enum: [cache, database]
    ErrorResponse:
      type: object
      properties:
        error:
          type: string
        message:
          type: string
        request_id:
          type: string
```

### 4.2 Kafka Event Schemas

#### Consumer: User Registration Event

```json
{
  "topic": "user.registration.completed",
  "schema": {
    "type": "object",
    "properties": {
      "uidx": {
        "type": "string",
        "format": "uuid",
        "description": "User identifier"
      },
      "platform_type": {
        "type": "string",
        "enum": ["APP", "WEB", "M-SITE"],
        "description": "Platform where registration occurred"
      },
      "registered_at": {
        "type": "string",
        "format": "date-time",
        "description": "Registration timestamp"
      },
      "event_id": {
        "type": "string",
        "format": "uuid",
        "description": "Unique event identifier for idempotency"
      }
    },
    "required": ["uidx", "platform_type", "registered_at", "event_id"]
  }
}
```

#### Producer: Key Generated Event

```json
{
  "topic": "sharing.key.generated",
  "schema": {
    "type": "object",
    "properties": {
      "uidx": {
        "type": "string",
        "format": "uuid"
      },
      "sharing_key": {
        "type": "string",
        "pattern": "^[A-Za-z0-9]{10,22}$"
      },
      "platform_type": {
        "type": "string",
        "enum": ["APP", "WEB", "M-SITE"]
      },
      "generated_at": {
        "type": "string",
        "format": "date-time"
      },
      "event_type": {
        "type": "string",
        "enum": ["NEW_REGISTRATION", "BACKFILL"]
      }
    },
    "required": ["uidx", "sharing_key", "platform_type", "generated_at", "event_type"]
  }
}
```

---

## 5. Internal Components Design

### 5.1 Key Generation Algorithm

```java
@Component
public class SharingKeyGenerator {
    
    private static final String BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final int KEY_LENGTH = 16;
    
    /**
     * Generates a unique Base62 sharing key from UUID
     * Algorithm:
     * 1. Take UUID bytes
     * 2. Apply murmur3 hash for distribution
     * 3. Encode to Base62
     * 4. Ensure uniqueness via collision check
     */
    public String generateKey(UUID uidx) {
        // Step 1: Hash UUID for better distribution
        byte[] uuidBytes = uuidToBytes(uidx);
        long hash = Hashing.murmur3_128().hashBytes(uuidBytes).asLong();
        
        // Step 2: Encode to Base62
        String key = encodeBase62(hash, KEY_LENGTH);
        
        return key;
    }
    
    private String encodeBase62(long value, int length) {
        StringBuilder sb = new StringBuilder();
        long num = Math.abs(value);
        
        while (num > 0) {
            sb.append(BASE62.charAt((int) (num % 62)));
            num /= 62;
        }
        
        // Pad to fixed length
        while (sb.length() < length) {
            sb.append(BASE62.charAt(0));
        }
        
        return sb.reverse().toString();
    }
}
```

### 5.2 Caching Strategy Implementation

```java
@Service
public class SharingKeyCacheService {
    
    private final ReactiveRedisTemplate<String, String> redisTemplate;
    private static final Duration CACHE_TTL = Duration.ofHours(24);
    private static final String KEY_PREFIX = "sgm:key:";
    
    /**
     * Cache-Aside Pattern Implementation
     */
    public Mono<String> getSharingKey(UUID uidx) {
        String cacheKey = KEY_PREFIX + uidx.toString();
        
        return redisTemplate.opsForValue()
            .get(cacheKey)
            .switchIfEmpty(Mono.defer(() -> {
                // Cache miss - fetch from DB
                return fetchFromDatabase(uidx)
                    .flatMap(key -> redisTemplate.opsForValue()
                        .set(cacheKey, key, CACHE_TTL)
                        .thenReturn(key));
            }));
    }
    
    /**
     * Write-Through Cache Update
     */
    public Mono<Boolean> cacheSharingKey(UUID uidx, String sharingKey) {
        String cacheKey = KEY_PREFIX + uidx.toString();
        return redisTemplate.opsForValue()
            .set(cacheKey, sharingKey, CACHE_TTL);
    }
    
    /**
     * Invalidate cache entry
     */
    public Mono<Long> invalidateKey(UUID uidx) {
        String cacheKey = KEY_PREFIX + uidx.toString();
        return redisTemplate.delete(cacheKey);
    }
}
```

### 5.3 Idempotency Implementation

```java
@Service
public class IdempotentKeyGenerationService {
    
    /**
     * Idempotent key generation using database unique constraint
     * 
     * Strategy:
     * 1. Try to insert (ON CONFLICT DO NOTHING)
     * 2. If insert succeeds, new key generated
     * 3. If insert skipped (conflict), fetch existing key
     * 4. Both paths return same result for same input
     */
    @Transactional
    public SharingKeyRegistry generateKey(UUID uidx, PlatformType platformType) {
        // Generate key
        String sharingKey = keyGenerator.generateKey(uidx);
        
        try {
            // Attempt insert with conflict handling
            SharingKeyRegistry registry = new SharingKeyRegistry();
            registry.setUidx(uidx);
            registry.setSharingKey(sharingKey);
            registry.setPlatformType(platformType);
            
            return repository.save(registry); // Succeeds if new
            
        } catch (DataIntegrityViolationException e) {
            // Key already exists - fetch and return
            return repository.findByUidx(uidx)
                .orElseThrow(() -> new IllegalStateException("Race condition detected"));
        }
    }
}
```

---

## 6. Error Handling & Edge Cases

### 6.1 Error Codes and Responses

| Error Code | HTTP Status | Scenario | Client Action |
|------------|-------------|----------|---------------|
| `KEY_NOT_FOUND` | 404 | uidx exists but no sharing_key (not yet backfilled) | Proceed without key |
| `INVALID_UUID` | 400 | Malformed UUID in request | Log and alert |
| `RATE_LIMITED` | 429 | Too many requests from client | Backoff and retry |
| `SERVICE_UNAVAILABLE` | 503 | Registry unavailable (fail-safe) | Proceed without key |
| `INTERNAL_ERROR` | 500 | Unexpected error | Retry with exponential backoff |

### 6.2 Edge Case Handling

| Edge Case | Handling Strategy |
|-----------|-------------------|
| **UUID Collision** | Extremely rare with UUID v4 (1 in 2^122); log alert if detected |
| **Sharing Key Collision** | Retry with offset hash (max 3 attempts); alert if persistent |
| **Cache/DB Inconsistency** | Cache-aside pattern refreshes from DB on miss |
| **Backfill Interruption** | Checkpoint-based resumption from last_processed_uidx |
| **Concurrent Key Generation** | Database unique constraint ensures single winner |
| **Redis Failure** | Direct DB access with circuit breaker; 10-50ms latency acceptable |

---

## 7. Deployment View

### 7.1 Kubernetes Topology

```plantuml
@startuml
!define K8S component

cloud "Kubernetes Cluster" {
    component "Ingress Controller" as Ingress
    
    package "SGM Namespace" {
        component "SGM Pod 1" as Pod1
        component "SGM Pod 2" as Pod2
        component "SGM Pod N" as PodN
        
        database "PostgreSQL\nStatefulSet" as PG
        database "Redis\nCluster" as Redis
        
        queue "Kafka\nConsumer Group" as Kafka
    }
}

cloud "AWS/GCP" {
    database "PostgreSQL\nPrimary" as PGPrimary
    database "PostgreSQL\nReplica" as PGReplica
    database "Redis\nPrimary" as RedisPrimary
    database "Redis\nReplica" as RedisReplica
}

Ingress --> Pod1
Ingress --> Pod2
Ingress --> PodN

Pod1 --> PG
Pod2 --> PG
PodN --> PG

Pod1 --> Redis
Pod2 --> Redis
PodN --> Redis

Pod1 --> Kafka
Pod2 --> Kafka
PodN --> Kafka

PG --> PGPrimary
PG --> PGReplica

Redis --> RedisPrimary
Redis --> RedisReplica

@enduml
```

### 7.2 BCP/DR Configuration

| Component | Primary | Replica | Failover |
|-----------|---------|---------|----------|
| **PostgreSQL** | AWS RDS Primary | Cross-AZ Standby | Automatic (< 60s) |
| **Redis** | ElastiCache Primary | Read Replica | Manual promotion |
| **Application** | K8s Deployment | Multi-AZ pods | Automatic (K8s) |
| **Kafka** | MSK Cluster | Multi-broker | Automatic |

---

## 8. Security Considerations

### 8.1 Authentication & Authorization

| Layer | Mechanism | Notes |
|-------|-----------|-------|
| **API Gateway** | JWT validation | Tokens from Account Service |
| **Service-to-Service** | mTLS | Internal cluster communication |
| **Database** | IAM auth | AWS RDS IAM integration |
| **Redis** | Auth token | ElastiCache auth |

### 8.2 Data Protection

| Data | Classification | Protection |
|------|---------------|------------|
| **uidx** | Internal | Encrypted in transit (TLS 1.3), at rest (AES-256) |
| **sharing_key** | Public | Opaque by design; no sensitive data |
| **Platform Type** | Internal | Standard handling |

### 8.3 PII Compliance

Based on Myntra PII guidelines:
- **System Classification**: Internal (Green)
- **No PII**: sharing_key is opaque and non-reversible
- **Audit**: All key generation logged with uidx hash (not raw UUID)

---

## 9. Monitoring & Observability

### 9.1 Key Metrics

| Metric | Type | Alert Threshold |
|--------|------|-----------------|
| `sgm.key.retrieval.latency` | Histogram | P95 > 10ms |
| `sgm.key.cache.hit_rate` | Gauge | < 90% |
| `sgm.key.generation.rate` | Counter | N/A |
| `sgm.backfill.progress` | Gauge | Stalled > 5 min |
| `sgm.db.connections.active` | Gauge | > 80% of pool |
| `sgm.errors.count` | Counter | > 10/min |

### 9.2 Alerting Rules

```yaml
alerts:
  - name: HighLatency
    condition: sgm_key_retrieval_latency_p95 > 10ms
    duration: 5m
    severity: warning
    
  - name: CacheLowHitRate
    condition: sgm_key_cache_hit_rate < 0.9
    duration: 10m
    severity: warning
    
  - name: DatabaseUnavailable
    condition: sgm_db_connections_active == 0
    duration: 1m
    severity: critical
    
  - name: BackfillStalled
    condition: rate(sgm_backfill_progress[5m]) == 0
    duration: 5m
    severity: warning
```

---

## 10. Review Feedback

| Feedback | Status | Notes |
|----------|--------|-------|
| | | Pending review |
