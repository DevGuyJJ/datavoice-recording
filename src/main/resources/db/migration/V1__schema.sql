CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- ---------------------------------------------------------------- users
CREATE TABLE app_user (
    id            BIGSERIAL PRIMARY KEY,
    username      TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    role          TEXT NOT NULL CHECK (role IN ('ADMIN', 'ANALYST')),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ------------------------------------------------- event idempotency log
-- Inserted in the same transaction as the state change it guards.
CREATE TABLE processed_event (
    event_id     TEXT PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ------------------------------------------------------------ recordings
-- One row per call. STOP_PENDING = a stop arrived before its start.
CREATE TABLE recording_session (
    id          UUID PRIMARY KEY,
    call_id     TEXT NOT NULL,
    device_id   TEXT NOT NULL,
    started_at  TIMESTAMPTZ,
    stopped_at  TIMESTAMPTZ,
    duration_ms BIGINT,
    status      TEXT NOT NULL,
    file_path   TEXT,                 -- relative to the storage base dir; the media itself is never in the DB
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uq_recording_call UNIQUE (call_id),
    CONSTRAINT chk_status CHECK (status IN ('STARTED', 'STOPPED', 'STOP_PENDING')),
    CONSTRAINT chk_state_shape CHECK (
        (status = 'STARTED'      AND started_at IS NOT NULL AND stopped_at IS NULL
                                 AND duration_ms IS NULL AND file_path IS NOT NULL)
     OR (status = 'STOP_PENDING' AND started_at IS NULL AND stopped_at IS NOT NULL
                                 AND duration_ms IS NULL AND file_path IS NULL)
     OR (status = 'STOPPED'      AND started_at IS NOT NULL AND stopped_at IS NOT NULL
                                 AND duration_ms IS NOT NULL AND file_path IS NOT NULL)
    ),
    CONSTRAINT chk_time_order CHECK (started_at IS NULL OR stopped_at IS NULL OR stopped_at >= started_at),
    CONSTRAINT chk_duration CHECK (duration_ms IS NULL OR duration_ms >= 0)
);

-- A device cannot have two overlapping sessions (an active session extends to infinity).
ALTER TABLE recording_session ADD CONSTRAINT ex_no_overlap_per_device
    EXCLUDE USING gist (
        device_id WITH =,
        tstzrange(started_at, COALESCE(stopped_at, 'infinity'::timestamptz), '[)') WITH &&
    ) WHERE (started_at IS NOT NULL);

CREATE INDEX idx_recording_device_started ON recording_session (device_id, started_at DESC);
CREATE INDEX idx_recording_started ON recording_session (started_at DESC);

CREATE TABLE recording_transcript (
    recording_id UUID PRIMARY KEY REFERENCES recording_session (id) ON DELETE CASCADE,
    content      TEXT NOT NULL,      -- "Transcript: ... Summary: ..." as one field
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- -------------------------------------------------------------- location
-- geography(Point, 4326): WGS84 lon/lat, distances in metres. SRID is enforced by the column type.
CREATE TABLE location_ping (
    id          BIGSERIAL PRIMARY KEY,
    device_id   TEXT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL,
    geom        geography(Point, 4326) NOT NULL,
    CONSTRAINT uq_ping_device_time UNIQUE (device_id, recorded_at)   -- also serves last-known and range queries
);

CREATE INDEX idx_ping_geom ON location_ping USING gist (geom);       -- for future radius / bbox queries
