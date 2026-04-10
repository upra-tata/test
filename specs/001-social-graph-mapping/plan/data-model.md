# Data Model Design

**Feature**: Social Graph Mapping (SGM)  
**Date**: 2026-04-10  
**Database**: PostgreSQL 16

---

## 1. Entity Overview

```
┌─────────────────────────────┐       ┌─────────────────────────────┐
│  sharing_key_registry       │◄──────┤  registry_metadata          │
├─────────────────────────────┤  1:1  ├─────────────────────────────┤
│ PK  uidx (UUID)             │       │ PK  sharing_key (VARCHAR)    │
│ UK  sharing_key (VARCHAR)   │       │     is_active (BOOLEAN)     │
│     platform_type (ENUM)    │       │     last_fetched_at (TS)    │
│     created_at (TIMESTAMP)  │       │     fetch_count (BIGINT)    │
│     version (BIGINT)        │       └─────────────────────────────┘
└─────────────────────────────┘

┌─────────────────────────────┐
│  backfill_progress          │
├─────────────────────────────┤
│ PK  id (BIGSERIAL)           │
│ UK  job_name (VARCHAR)       │
│     last_processed_uidx (UUID)│
│     processed_count (BIGINT) │
│     total_count (BIGINT)     │
│     status (ENUM)            │
│     started_at (TIMESTAMP)   │
│     completed_at (TIMESTAMP) │
│     checkpoint_at (TIMESTAMP)│
│     error_message (TEXT)     │
│     created_at (TIMESTAMP)   │
│     updated_at (TIMESTAMP)   │
└─────────────────────────────┘
```

---

## 2. Table Definitions

### 2.1 sharing_key_registry

**Purpose**: Primary storage for UUID to sharing_key mapping  
**Volume**: ~10 million rows (grows with new users)  
**Growth Rate**: ~50,000 new rows/day  
**Access Pattern**: Read-heavy (95% reads, 5% writes)

```sql
CREATE TABLE sharing_key_registry (
    -- Primary Key
    uidx UUID NOT NULL,
    
    -- Core Columns
    sharing_key VARCHAR(22) NOT NULL,
    platform_type VARCHAR(10) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 1,
    
    -- Constraints
    CONSTRAINT pk_sharing_key_registry PRIMARY KEY (uidx),
    CONSTRAINT uk_sharing_key UNIQUE (sharing_key),
    CONSTRAINT chk_platform_type CHECK (platform_type IN ('APP', 'WEB', 'M-SITE')),
    CONSTRAINT chk_sharing_key_format CHECK (sharing_key ~ '^[A-Za-z0-9]+$'),
    CONSTRAINT chk_sharing_key_length CHECK (LENGTH(sharing_key) BETWEEN 10 AND 22)
);
```

**Column Details**:

| Column | Type | Nullable | Default | Description |
|--------|------|----------|---------|-------------|
| `uidx` | UUID | NO | - | User identifier (UUID v4) |
| `sharing_key` | VARCHAR(22) | NO | - | Base62 encoded key (URL-safe) |
| `platform_type` | VARCHAR(10) | NO | - | Platform where key generated |
| `created_at` | TIMESTAMP TZ | NO | CURRENT_TIMESTAMP | Record creation time |
| `version` | BIGINT | NO | 1 | Optimistic locking version |

**Indexes**:

```sql
-- Primary key index (automatically created)
-- Index: pk_sharing_key_registry on uidx

-- Unique constraint index (automatically created)
-- Index: uk_sharing_key on sharing_key

-- Platform filtering (for analytics/reporting)
CREATE INDEX idx_sharing_key_platform ON sharing_key_registry(platform_type);

-- Time-based queries (for backfill monitoring)
CREATE INDEX idx_sharing_key_created ON sharing_key_registry(created_at);
```

**Storage Estimation**:

| Component | Size per Row | 10M Rows | Annual Growth |
|-----------|-------------|----------|---------------|
| uidx | 16 bytes | 160 MB | +0.8 MB/day |
| sharing_key | ~16 bytes | 160 MB | +0.8 MB/day |
| platform_type | ~4 bytes | 40 MB | +0.2 MB/day |
| created_at | 8 bytes | 80 MB | +0.4 MB/day |
| version | 8 bytes | 80 MB | +0.4 MB/day |
| **Total** | ~52 bytes | **~520 MB** | **+2.6 MB/day** |
| Indexes | ~30 bytes | ~300 MB | +1.5 MB/day |
| **Grand Total** | - | **~820 MB** | **+4.1 MB/day** |

---

### 2.2 registry_metadata

**Purpose**: Usage tracking and operational metadata  
**Volume**: 1:1 with sharing_key_registry  
**Access Pattern**: Write-heavy on fetch operations

```sql
CREATE TABLE registry_metadata (
    -- Primary Key (same as sharing_key for 1:1 relationship)
    sharing_key VARCHAR(22) NOT NULL,
    
    -- Core Columns
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    last_fetched_at TIMESTAMP WITH TIME ZONE,
    fetch_count BIGINT NOT NULL DEFAULT 0,
    
    -- Constraints
    CONSTRAINT pk_registry_metadata PRIMARY KEY (sharing_key),
    CONSTRAINT fk_metadata_registry FOREIGN KEY (sharing_key) 
        REFERENCES sharing_key_registry(sharing_key)
        ON DELETE CASCADE
);
```

**Column Details**:

| Column | Type | Nullable | Default | Description |
|--------|------|----------|---------|-------------|
| `sharing_key` | VARCHAR(22) | NO | - | Foreign key to registry |
| `is_active` | BOOLEAN | NO | TRUE | Key status flag |
| `last_fetched_at` | TIMESTAMP TZ | YES | NULL | Last cache retrieval |
| `fetch_count` | BIGINT | NO | 0 | Total fetch operations |

**Indexes**:

```sql
-- Primary key (automatically created)

-- Active keys filtering (common query pattern)
CREATE INDEX idx_metadata_active ON registry_metadata(is_active) 
    WHERE is_active = TRUE;

-- Analytics: keys not fetched recently (cleanup candidates)
CREATE INDEX idx_metadata_last_fetched ON registry_metadata(last_fetched_at);
```

**Storage Estimation**:

| Component | Size per Row | 10M Rows |
|-----------|-------------|----------|
| sharing_key | ~16 bytes | 160 MB |
| is_active | 1 byte | 10 MB |
| last_fetched_at | 8 bytes | 80 MB |
| fetch_count | 8 bytes | 80 MB |
| **Total** | ~33 bytes | **~330 MB** |

---

### 2.3 backfill_progress

**Purpose**: Checkpoint tracking for backfill job resumption  
**Volume**: Low (few rows per backfill job)  
**Access Pattern**: Read/Write during backfill only

```sql
CREATE TABLE backfill_progress (
    -- Primary Key
    id BIGSERIAL NOT NULL,
    
    -- Core Columns
    job_name VARCHAR(100) NOT NULL,
    last_processed_uidx UUID,
    processed_count BIGINT NOT NULL DEFAULT 0,
    total_count BIGINT,
    status VARCHAR(20) NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE,
    checkpoint_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    error_message TEXT,
    
    -- Audit Columns
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    
    -- Constraints
    CONSTRAINT pk_backfill_progress PRIMARY KEY (id),
    CONSTRAINT uk_backfill_job_name UNIQUE (job_name),
    CONSTRAINT chk_backfill_status CHECK (status IN ('IN_PROGRESS', 'PAUSED', 'COMPLETED', 'FAILED'))
);

-- Trigger for updated_at
CREATE OR REPLACE FUNCTION update_updated_at_column()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ language 'plpgsql';

CREATE TRIGGER trg_backfill_progress_updated_at 
    BEFORE UPDATE ON backfill_progress 
    FOR EACH ROW 
    EXECUTE FUNCTION update_updated_at_column();
```

**Column Details**:

| Column | Type | Nullable | Default | Description |
|--------|------|----------|---------|-------------|
| `id` | BIGSERIAL | NO | Auto | Surrogate key |
| `job_name` | VARCHAR(100) | NO | - | Unique job identifier |
| `last_processed_uidx` | UUID | YES | NULL | Resume position |
| `processed_count` | BIGINT | NO | 0 | Users processed |
| `total_count` | BIGINT | YES | NULL | Total users to process |
| `status` | VARCHAR(20) | NO | - | Job status enum |
| `started_at` | TIMESTAMP TZ | NO | CURRENT_TIMESTAMP | Job start time |
| `completed_at` | TIMESTAMP TZ | YES | NULL | Job end time |
| `checkpoint_at` | TIMESTAMP TZ | NO | CURRENT_TIMESTAMP | Last checkpoint |
| `error_message` | TEXT | YES | NULL | Error details |
| `created_at` | TIMESTAMP TZ | NO | CURRENT_TIMESTAMP | Record creation |
| `updated_at` | TIMESTAMP TZ | NO | CURRENT_TIMESTAMP | Last update |

**Indexes**:

```sql
-- Primary key (automatically created)
-- Unique constraint on job_name (automatically created)

-- Status queries for monitoring
CREATE INDEX idx_backfill_status ON backfill_progress(status);
```

---

## 3. Relationships

```
s sharing_key_registry ||--|| registry_metadata : has
sharing_key_registry {
  UUID uidx PK
  VARCHAR sharing_key UK
  VARCHAR platform_type
  TIMESTAMP created_at
  BIGINT version
}

registry_metadata {
  VARCHAR sharing_key PK, FK
  BOOLEAN is_active
  TIMESTAMP last_fetched_at
  BIGINT fetch_count
}

backfill_progress {
  BIGSERIAL id PK
  VARCHAR job_name UK
  UUID last_processed_uidx
  BIGINT processed_count
  BIGINT total_count
  VARCHAR status
  TIMESTAMP started_at
  TIMESTAMP completed_at
  TIMESTAMP checkpoint_at
  TEXT error_message
  TIMESTAMP created_at
  TIMESTAMP updated_at
}
```

---

## 4. Constraints Reference

| Table | Constraint | Type | Purpose |
|-------|------------|------|---------|
| sharing_key_registry | pk_sharing_key_registry | Primary Key | UUID uniqueness |
| sharing_key_registry | uk_sharing_key | Unique | sharing_key uniqueness |
| sharing_key_registry | chk_platform_type | Check | Valid platform values |
| sharing_key_registry | chk_sharing_key_format | Check | Base62 format |
| sharing_key_registry | chk_sharing_key_length | Check | Length bounds (10-22) |
| registry_metadata | pk_registry_metadata | Primary Key | sharing_key uniqueness |
| registry_metadata | fk_metadata_registry | Foreign Key | Referential integrity |
| backfill_progress | pk_backfill_progress | Primary Key | ID uniqueness |
| backfill_progress | uk_backfill_job_name | Unique | Job name uniqueness |
| backfill_progress | chk_backfill_status | Check | Valid status values |

---

## 5. Access Patterns

### 5.1 Key Retrieval (Hot Path)

```sql
-- Cache Miss - Fetch from DB
SELECT sharing_key, platform_type 
FROM sharing_key_registry 
WHERE uidx = ?;

-- Update metadata (async)
UPDATE registry_metadata 
SET last_fetched_at = CURRENT_TIMESTAMP, 
    fetch_count = fetch_count + 1 
WHERE sharing_key = ?;
```

**Frequency**: 5,000 RPS (peak)  
**Target Latency**: < 10ms (with cache)  
**Index Used**: `pk_sharing_key_registry` (uuid)

### 5.2 Key Generation

```sql
-- Idempotent insert
INSERT INTO sharing_key_registry (uidx, sharing_key, platform_type, version)
VALUES (?, ?, ?, 1)
ON CONFLICT (uidx) DO NOTHING
RETURNING sharing_key;

-- If conflict, fetch existing
SELECT sharing_key FROM sharing_key_registry WHERE uidx = ?;

-- Insert metadata
INSERT INTO registry_metadata (sharing_key, is_active, fetch_count)
VALUES (?, TRUE, 0);
```

**Frequency**: 50,000/day (new users) + 1,000/min (backfill)  
**Index Used**: `pk_sharing_key_registry` (uuid), `uk_sharing_key`

### 5.3 Backfill Checkpoint

```sql
-- Save checkpoint
UPDATE backfill_progress 
SET last_processed_uidx = ?, 
    processed_count = ?,
    checkpoint_at = CURRENT_TIMESTAMP,
    updated_at = CURRENT_TIMESTAMP
WHERE job_name = ?;

-- Query progress
SELECT * FROM backfill_progress WHERE job_name = ?;
```

**Frequency**: Every 100 users (10 checkpoints/min during backfill)  
**Index Used**: `uk_backfill_job_name`

---

## 6. Data Lifecycle

### 6.1 Retention

| Data Type | Retention | Rationale |
|-----------|-----------|-----------|
| sharing_key_registry | Indefinite | Keys are immutable and required for attribution |
| registry_metadata | Indefinite | Usage history required |
| backfill_progress | 90 days | Historical tracking only |

### 6.2 Archival

**Not Applicable**: All sharing_key data must be retained indefinitely for attribution tracking.

### 6.3 Backup

| Table | Backup Strategy | RPO |
|-------|-----------------|-----|
| sharing_key_registry | Continuous (RDS automated) | 0 (synchronous replica) |
| registry_metadata | Daily snapshots | 24 hours |
| backfill_progress | Daily snapshots | 24 hours |

---

## 7. Flyway Migration Scripts

### V1__init_schema.sql

```sql
-- Create sharing_key_registry table
CREATE TABLE sharing_key_registry (
    uidx UUID NOT NULL,
    sharing_key VARCHAR(22) NOT NULL,
    platform_type VARCHAR(10) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 1,
    
    CONSTRAINT pk_sharing_key_registry PRIMARY KEY (uidx),
    CONSTRAINT uk_sharing_key UNIQUE (sharing_key),
    CONSTRAINT chk_platform_type CHECK (platform_type IN ('APP', 'WEB', 'M-SITE')),
    CONSTRAINT chk_sharing_key_format CHECK (sharing_key ~ '^[A-Za-z0-9]+$'),
    CONSTRAINT chk_sharing_key_length CHECK (LENGTH(sharing_key) BETWEEN 10 AND 22)
);

-- Create registry_metadata table
CREATE TABLE registry_metadata (
    sharing_key VARCHAR(22) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    last_fetched_at TIMESTAMP WITH TIME ZONE,
    fetch_count BIGINT NOT NULL DEFAULT 0,
    
    CONSTRAINT pk_registry_metadata PRIMARY KEY (sharing_key),
    CONSTRAINT fk_metadata_registry FOREIGN KEY (sharing_key) 
        REFERENCES sharing_key_registry(sharing_key)
        ON DELETE CASCADE
);

-- Create backfill_progress table
CREATE TABLE backfill_progress (
    id BIGSERIAL NOT NULL,
    job_name VARCHAR(100) NOT NULL,
    last_processed_uidx UUID,
    processed_count BIGINT NOT NULL DEFAULT 0,
    total_count BIGINT,
    status VARCHAR(20) NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE,
    checkpoint_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    error_message TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    
    CONSTRAINT pk_backfill_progress PRIMARY KEY (id),
    CONSTRAINT uk_backfill_job_name UNIQUE (job_name),
    CONSTRAINT chk_backfill_status CHECK (status IN ('IN_PROGRESS', 'PAUSED', 'COMPLETED', 'FAILED'))
);

-- Create indexes
CREATE INDEX idx_sharing_key_platform ON sharing_key_registry(platform_type);
CREATE INDEX idx_sharing_key_created ON sharing_key_registry(created_at);
CREATE INDEX idx_metadata_active ON registry_metadata(is_active) WHERE is_active = TRUE;
CREATE INDEX idx_metadata_last_fetched ON registry_metadata(last_fetched_at);
CREATE INDEX idx_backfill_status ON backfill_progress(status);

-- Create updated_at trigger function
CREATE OR REPLACE FUNCTION update_updated_at_column()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ language 'plpgsql';

-- Attach trigger to backfill_progress
CREATE TRIGGER trg_backfill_progress_updated_at 
    BEFORE UPDATE ON backfill_progress 
    FOR EACH ROW 
    EXECUTE FUNCTION update_updated_at_column();

-- Add comments
COMMENT ON TABLE sharing_key_registry IS 'Primary registry for UUID to sharing_key mapping';
COMMENT ON COLUMN sharing_key_registry.uidx IS 'User identifier (UUID) - internal unique ID';
COMMENT ON COLUMN sharing_key_registry.sharing_key IS 'Opaque Base62 encoded sharing key (URL-safe)';
COMMENT ON COLUMN sharing_key_registry.platform_type IS 'Platform where key was generated: APP, WEB, M-SITE';

COMMENT ON TABLE registry_metadata IS 'Usage metadata for sharing keys';
COMMENT ON TABLE backfill_progress IS 'Checkpoint tracking for backfill job resumption';
```

---

## 8. Entity Classes (JPA)

### SharingKeyRegistry.java

```java
@Entity
@Table(name = "sharing_key_registry", 
    indexes = {
        @Index(name = "idx_sharing_key_platform", columnList = "platformType"),
        @Index(name = "idx_sharing_key_created", columnList = "createdAt")
    }
)
public class SharingKeyRegistry {
    
    @Id
    @Column(name = "uidx", nullable = false, updatable = false)
    private UUID uidx;
    
    @Column(name = "sharing_key", nullable = false, length = 22, unique = true)
    private String sharingKey;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "platform_type", nullable = false, length = 10)
    private PlatformType platformType;
    
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    
    @Version
    @Column(name = "version", nullable = false)
    private Long version;
    
    @OneToOne(mappedBy = "sharingKey", cascade = CascadeType.ALL, orphanRemoval = true)
    private RegistryMetadata metadata;
    
    // Getters, setters, constructors
}
```

### RegistryMetadata.java

```java
@Entity
@Table(name = "registry_metadata",
    indexes = {
        @Index(name = "idx_metadata_active", columnList = "isActive"),
        @Index(name = "idx_metadata_last_fetched", columnList = "lastFetchedAt")
    }
)
public class RegistryMetadata {
    
    @Id
    @Column(name = "sharing_key", nullable = false, length = 22)
    private String sharingKey;
    
    @OneToOne
    @MapsId
    @JoinColumn(name = "sharing_key")
    private SharingKeyRegistry registry;
    
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;
    
    @Column(name = "last_fetched_at")
    private Instant lastFetchedAt;
    
    @Column(name = "fetch_count", nullable = false)
    private Long fetchCount = 0L;
    
    // Getters, setters, constructors
}
```

### BackfillProgress.java

```java
@Entity
@Table(name = "backfill_progress",
    indexes = {
        @Index(name = "idx_backfill_status", columnList = "status")
    }
)
public class BackfillProgress {
    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;
    
    @Column(name = "job_name", nullable = false, unique = true, length = 100)
    private String jobName;
    
    @Column(name = "last_processed_uidx")
    private UUID lastProcessedUidx;
    
    @Column(name = "processed_count", nullable = false)
    private Long processedCount = 0L;
    
    @Column(name = "total_count")
    private Long totalCount;
    
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private BackfillStatus status;
    
    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;
    
    @Column(name = "completed_at")
    private Instant completedAt;
    
    @Column(name = "checkpoint_at", nullable = false)
    private Instant checkpointAt;
    
    @Column(name = "error_message")
    private String errorMessage;
    
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    
    // Getters, setters, constructors
}
```

---

## 9. Redis Cache Schema

### 9.1 Key Patterns

```
# Sharing Key Cache
Pattern: sgm:key:{uidx}
Type: String
Value: {sharing_key}
TTL: 86400 seconds (24 hours)
Example: sgm:key:550e8400-e29b-41d4-a716-446655440000 -> "aK9mP2vL7xZ"

# Backfill Checkpoint Cache (optional, for faster access)
Pattern: sgm:backfill:{job_name}:checkpoint
Type: Hash
Fields:
  - last_processed_uidx: {uuid}
  - processed_count: {count}
  - status: {status}
TTL: No expiration (deleted on completion)

# Statistics Cache
Pattern: sgm:stats:daily:{yyyy-MM-dd}
Type: Hash
Fields:
  - keys_generated: {count}
  - keys_retrieved: {count}
  - cache_hits: {count}
  - cache_misses: {count}
TTL: 7776000 seconds (90 days)
```

### 9.2 Redis Commands

```bash
# Set with TTL
SET sgm:key:550e8400-e29b-41d4-a716-446655440000 "aK9mP2vL7xZ" EX 86400

# Get
GET sgm:key:550e8400-e29b-41d4-a716-446655440000

# Delete (for invalidation)
DEL sgm:key:550e8400-e29b-41d4-a716-446655440000

# Batch operations (for backfill)
MSET key1 value1 key2 value2 key3 value3

# Hash operations (for checkpoint)
HSET sgm:backfill:batch-001:checkpoint last_processed_uidx "550e8400..." processed_count 15000
HGETALL sgm:backfill:batch-001:checkpoint
```

---

## 10. Performance Projections

### 10.1 Query Performance

| Query | Index Used | Estimated Time | Notes |
|-------|------------|----------------|-------|
| SELECT by uidx | PK | 1-2ms | UUID lookup |
| SELECT by sharing_key | UK | 1-2ms | Reverse lookup |
| INSERT key | PK + UK | 5-10ms | Write + indexes |
| UPDATE checkpoint | UK | 3-5ms | Small row |
| Count by platform | IDX | 100-500ms | Full index scan |

### 10.2 Connection Pool Sizing

| Parameter | Value | Rationale |
|-----------|-------|-----------|
| Min Idle | 10 | Baseline connections |
| Max Active | 50 | Peak load handling |
| Max Wait | 5s | Fail fast if saturated |
| Validation Query | SELECT 1 | Connection health |

### 10.3 Storage Growth

| Period | sharing_key_registry | registry_metadata | Total |
|--------|----------------------|-------------------|-------|
| Initial (10M users) | 520 MB | 330 MB | 850 MB |
| Year 1 (28M users) | 1.5 GB | 1.0 GB | 2.5 GB |
| Year 2 (46M users) | 2.5 GB | 1.6 GB | 4.1 GB |
| Year 3 (64M users) | 3.5 GB | 2.2 GB | 5.7 GB |

*Assumes 50,000 new users/day*
