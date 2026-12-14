-- Records when each external data source was last refreshed into the cache.
-- The UI uses this to show how old the cached values are when a source is down.
CREATE TABLE data_refresh (
    source        VARCHAR(64) PRIMARY KEY,   -- e.g. 'sleeper_players', 'fantasycalc_values'
    refreshed_at  TIMESTAMPTZ NOT NULL,
    status        VARCHAR(16) NOT NULL,      -- 'SUCCESS' or 'FAILED'
    detail        TEXT
);
