-- V1: Create sharing_key_registry table
-- Primary storage for UUID to sharing_key mapping
-- Volume: ~10 million rows (grows with new users)

CREATE TABLE IF NOT EXISTS sharing_key_registry (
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

-- Indexes for query optimization
CREATE INDEX IF NOT EXISTS idx_sharing_key_platform ON sharing_key_registry(platform_type);
CREATE INDEX IF NOT EXISTS idx_sharing_key_created ON sharing_key_registry(created_at);

-- Comments for documentation
COMMENT ON TABLE sharing_key_registry IS 'Primary registry storing 1:1 mapping between uidx and sharing_key';
COMMENT ON COLUMN sharing_key_registry.uidx IS 'User identifier (UUID v4) - Primary Key';
COMMENT ON COLUMN sharing_key_registry.sharing_key IS 'Base62 encoded key (URL-safe, 10-22 chars)';
COMMENT ON COLUMN sharing_key_registry.platform_type IS 'Platform where key was generated: APP, WEB, or M-SITE';
COMMENT ON COLUMN sharing_key_registry.created_at IS 'Record creation timestamp';
COMMENT ON COLUMN sharing_key_registry.version IS 'Optimistic locking version';
