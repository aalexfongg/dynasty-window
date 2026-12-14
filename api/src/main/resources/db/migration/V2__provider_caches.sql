-- Phase 2: caches for Sleeper and FantasyCalc.

-- data_refresh now tracks the last attempt separately from the last success, so a failed refresh doesn't hide
-- how old the data being served is. refreshed_at = last successful refresh (null until the first one).
ALTER TABLE data_refresh ALTER COLUMN refreshed_at DROP NOT NULL;
ALTER TABLE data_refresh ADD COLUMN last_attempt_at TIMESTAMPTZ;

-- Sleeper's NFL player catalog (~11k rows), refreshed at most once a day.
CREATE TABLE player (
    player_id   VARCHAR(16) PRIMARY KEY,         -- Sleeper player ID; team abbreviation for team defenses
    full_name   TEXT        NOT NULL,
    position    VARCHAR(8)  NOT NULL,
    team        VARCHAR(8),
    birth_date  DATE,
    age         SMALLINT,
    years_exp   SMALLINT,
    status      VARCHAR(32),
    updated_at  TIMESTAMPTZ NOT NULL
);

-- One row per fetch of one value format. Appending rather than overwriting means a value history only needs a
-- longer retention window, not a schema change.
CREATE TABLE value_snapshot (
    id          BIGSERIAL PRIMARY KEY,
    source      VARCHAR(32) NOT NULL,            -- 'fantasycalc'
    format_key  VARCHAR(64) NOT NULL,            -- e.g. 'dynasty-qb2-t12-ppr1'
    fetched_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX value_snapshot_latest ON value_snapshot (source, format_key, fetched_at DESC);

CREATE TABLE player_value (
    snapshot_id    BIGINT      NOT NULL REFERENCES value_snapshot (id) ON DELETE CASCADE,
    player_id      VARCHAR(16) NOT NULL,         -- Sleeper player ID, so values join to rosters directly
    name           TEXT        NOT NULL,
    position       VARCHAR(8)  NOT NULL,
    value          INTEGER     NOT NULL,
    redraft_value  INTEGER     NOT NULL,
    overall_rank   INTEGER     NOT NULL,
    position_rank  INTEGER     NOT NULL,
    trend_30_day   INTEGER     NOT NULL,
    PRIMARY KEY (snapshot_id, player_id)
);
CREATE INDEX player_value_player ON player_value (player_id);

CREATE TABLE pick_value (
    snapshot_id  BIGINT      NOT NULL REFERENCES value_snapshot (id) ON DELETE CASCADE,
    label        VARCHAR(64) NOT NULL,           -- e.g. '2027 1st (Early)' or '2026 Pick 1.04'
    season       SMALLINT    NOT NULL,
    round        SMALLINT    NOT NULL,
    tier         VARCHAR(8)  NOT NULL,           -- EARLY, MID, LATE or UNKNOWN
    slot         SMALLINT,                       -- set only for exact picks like 1.04
    value        INTEGER     NOT NULL,
    PRIMARY KEY (snapshot_id, label)
);

-- Raw Sleeper responses for league-scoped data (rosters, users, traded picks, transactions), with short TTLs.
-- Served stale, with their age, when Sleeper is down.
CREATE TABLE upstream_cache (
    cache_key   VARCHAR(255) PRIMARY KEY,
    body        JSONB        NOT NULL,
    fetched_at  TIMESTAMPTZ  NOT NULL
);
