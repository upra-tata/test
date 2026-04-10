-- V3: Create registry_metadata table
-- Tracks usage statistics and metadata for sharing keys

CREATE TABLE IF NOT EXISTS registry_metadata (
    -- Primary Key (shares key with sharing_key_registry)
    sharing_key VARCHAR(22) NOT NULL,

    -- Status
    is_active BOOLEAN NOT NULL DEFAULT true,

    -- Usage Statistics
    last_fetched_at TIMESTAMP WITH TIME ZONE,
    fetch_count BIGINT NOT NULL DEFAULT 0,

    -- Metadata
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    -- Constraints
    CONSTRAINT pk_registry_metadata PRIMARY KEY (sharing_key),
    CONSTRAINT fk_metadata_sharing_key FOREIGN KEY (sharing_key)
        REFERENCES sharing_key_registry(sharing_key)
        ON DELETE CASCADE
);

-- Index for active status queries
CREATE INDEX IF NOT EXISTS idx_metadata_active ON registry_metadata(is_active) WHERE is_active = true;

-- Trigger to auto-update updated_at timestamp
CREATE OR REPLACE FUNCTION update_registry_metadata_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_registry_metadata_updated ON registry_metadata;
CREATE TRIGGER trg_registry_metadata_updated
    BEFORE UPDATE ON registry_metadata
    FOR EACH ROW
    EXECUTE FUNCTION update_registry_metadata_timestamp();

-- Comments
COMMENT ON TABLE registry_metadata IS 'Metadata and usage statistics for sharing keys';
COMMENT ON COLUMN registry_metadata.sharing_key IS 'Sharing key (FK to sharing_key_registry)';
COMMENT ON COLUMN registry_metadata.is_active IS 'Whether the key is active';
COMMENT ON COLUMN registry_metadata.last_fetched_at IS 'Last time key was retrieved';
COMMENT ON COLUMN registry_metadata.fetch_count IS 'Total number of times key has been fetched';
