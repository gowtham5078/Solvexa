-- V5: Milestone 5 - Transactional Outbox, Idempotent Consumer Tracking, and Consumer Failure Logs

CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    topic VARCHAR(128) NOT NULL,
    partition_key VARCHAR(128) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    retry_count INTEGER NOT NULL DEFAULT 0,
    last_error VARCHAR(500) NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE NULL,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    CONSTRAINT chk_outbox_retry_non_negative CHECK (retry_count >= 0)
);

CREATE INDEX idx_outbox_status_next_attempt ON outbox_events (status, next_attempt_at, created_at);
CREATE INDEX idx_outbox_aggregate ON outbox_events (aggregate_type, aggregate_id);

CREATE TABLE processed_events (
    id UUID PRIMARY KEY,
    consumer_name VARCHAR(100) NOT NULL,
    event_id VARCHAR(128) NOT NULL,
    topic VARCHAR(128) NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_processed_events_consumer_event UNIQUE (consumer_name, event_id)
);

CREATE INDEX idx_processed_events_topic ON processed_events (topic);

CREATE TABLE consumer_failure_logs (
    id UUID PRIMARY KEY,
    consumer_name VARCHAR(100) NOT NULL,
    topic VARCHAR(128) NOT NULL,
    event_id VARCHAR(128) NULL,
    payload TEXT NOT NULL,
    error_message VARCHAR(1000) NOT NULL,
    failed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_consumer_failure_logs_failed_at ON consumer_failure_logs (failed_at);
