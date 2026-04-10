-- V2: Create backfill_progress table
-- Tracks progress of backfill jobs for existing users

CREATE TABLE IF NOT EXISTS backfill_progress (
    -- Primary Key
    id BIGSERIAL,

    -- Job Identification
    job_name VARCHAR(100) NOT NULL,

    -- Progress Tracking
    last_processed_uidx UUID,
    processed_count BIGINT NOT NULL DEFAULT 0,
    total_count BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',

    -- Timestamps
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    checkpoint_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,

    -- Error Handling
    error_message TEXT,

    -- Metadata
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,

    -- Constraints
    CONSTRAINT pk_backfill_progress PRIMARY KEY (id),
    CONSTRAINT uk_job_name UNIQUE (job_name),
    CONSTRAINT chk_status CHECK (status IN ('PENDING', 'RUNNING', 'PAUSED', 'COMPLETED', 'FAILED'))
);

-- Index for status queries
CREATE INDEX IF NOT EXISTS idx_backfill_status ON backfill_progress(status);

-- Trigger to auto-update updated_at timestamp
CREATE OR REPLACE FUNCTION update_backfill_progress_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_backfill_progress_updated ON backfill_progress;
CREATE TRIGGER trg_backfill_progress_updated
    BEFORE UPDATE ON backfill_progress
    FOR EACH ROW
    EXECUTE FUNCTION update_backfill_progress_timestamp();

-- Comments
COMMENT ON TABLE backfill_progress IS 'Tracks progress and status of user backfill jobs';
COMMENT ON COLUMN backfill_progress.job_name IS 'Unique name for the backfill job';
COMMENT ON COLUMN backfill_progress.last_processed_uidx IS 'Last user processed (for resume)';
COMMENT ON COLUMN backfill_progress.processed_count IS 'Number of users processed so far';
COMMENT ON COLUMN backfill_progress.total_count IS 'Total number of users to process';
COMMENT ON COLUMN backfill_progress.status IS 'Job status: PENDING, RUNNING, PAUSED, COMPLETED, FAILED';
COMMENT ON COLUMN backfill_progress.checkpoint_at IS 'Last time progress was saved';
