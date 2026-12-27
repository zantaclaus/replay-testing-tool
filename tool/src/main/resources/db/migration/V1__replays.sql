-- Rules for every migration (docs/architecture.md section 7, "Rolling deploy"):
-- additive only (new columns nullable or defaulted; no rename, drop or type change), and a lock_timeout,
-- so an instance of the previous version keeps working while this one is applied.
--
-- A new fixed word needs no migration, but two releases: the first can read the word, the second writes it. An
-- instance of the version before fails on a row whose word it does not know. The sets of words that grow with the
-- tool (causes, failures, reason kinds) therefore have no CHECK here; the code writes only the words it defines.
SET LOCAL lock_timeout = '5s';

-- Hours are written yyyyMMddHH, so their text order is their time order.
-- Fixed words (statuses, causes, reason kinds) are the same words the API and the report use.

CREATE TABLE replay (
    id                    uuid        PRIMARY KEY,
    handler               text        NOT NULL,
    image_commit          text        NOT NULL,
    image_digest          text        NOT NULL,
    from_hour             text        NOT NULL CHECK (from_hour ~ '^[0-9]{10}$'),
    to_hour               text        NOT NULL CHECK (to_hour ~ '^[0-9]{10}$'),
    lanes                 integer     NOT NULL CHECK (lanes BETWEEN 1 AND 64),
    coverage              boolean     NOT NULL,
    status                text        NOT NULL DEFAULT 'queued'
                          CHECK (status IN ('queued', 'running', 'finalizing', 'done', 'failed', 'stopped')),
    failure               text,
    requested_at          timestamptz NOT NULL DEFAULT now(),
    started_at            timestamptz,
    -- Set when nothing more will happen to the replay: its report is stored, or finalize was given up.
    -- A stopped replay keeps status 'stopped' and is still finalized, so this, not the status, ends it.
    finished_at           timestamptz,
    finalize_holder       uuid,
    -- A lease is stored as the time its holder promised to renew it by, so that an instance with another QUEUE_LEASE
    -- judges it by the holder's setting and not by its own.
    finalize_lease_until  timestamptz,
    finalize_attempts     integer     NOT NULL DEFAULT 0,
    report                jsonb,
    -- What only finalize reads (non_match_run, replay_hour.coverage) has been deleted.
    inputs_deleted        boolean     NOT NULL DEFAULT false,
    CHECK (from_hour <= to_hour)
);

-- The list: newest first.
CREATE INDEX replay_newest ON replay (requested_at DESC, id);
-- Oldest replay first, for the claim of hours, the claim of finalize and the queue position.
CREATE INDEX replay_unfinished ON replay (requested_at, id) WHERE finished_at IS NULL;
-- The ended replays whose finalize inputs are still to be deleted. Empty nearly always.
CREATE INDEX replay_inputs_kept ON replay (finished_at) WHERE finished_at IS NOT NULL AND NOT inputs_deleted;

CREATE TABLE replay_hour (
    replay_id         uuid        NOT NULL REFERENCES replay ON DELETE CASCADE,
    hour              text        NOT NULL CHECK (hour ~ '^[0-9]{10}$'),
    status            text        NOT NULL DEFAULT 'queued'
                      CHECK (status IN ('queued', 'running', 'finished', 'failed', 'stopped')),
    failure           text,
    holder            uuid,
    lease_until       timestamptz,
    -- The number of the latest attempt, which is also how often the hour was claimed.
    attempt           integer     NOT NULL DEFAULT 0,
    -- The attempts that count towards REPLAY_HOUR_ATTEMPTS.
    failed_attempts   integer     NOT NULL DEFAULT 0,
    solo              boolean     NOT NULL DEFAULT false,
    -- An hour that was given back to the queue after a failure of its own is not claimed again before this time.
    -- Null: it may be claimed at once.
    not_before        timestamptz,
    claimed_at        timestamptz,
    finished_at       timestamptz,
    runs_done         bigint      NOT NULL DEFAULT 0,
    runs_total        bigint,
    matched           bigint      NOT NULL DEFAULT 0,
    expected_mismatch bigint      NOT NULL DEFAULT 0,
    mismatch          bigint      NOT NULL DEFAULT 0,
    could_not_replay  bigint      NOT NULL DEFAULT 0,
    replay_errors     bigint      NOT NULL DEFAULT 0,
    rule_hits         jsonb,
    -- JaCoCo execution data. Null when the hour recorded none; coverage_failure then says why, if known.
    coverage          bytea,
    coverage_failure  text,
    PRIMARY KEY (replay_id, hour)
);

-- The claim (FOR UPDATE SKIP LOCKED), "does an older replay have claimable hours" and the count of waiting hours.
CREATE INDEX replay_hour_queued ON replay_hour (replay_id, hour) WHERE status = 'queued';
-- The heartbeat of one holder and the reaper's look for expired leases. Only hours in flight are in it.
CREATE INDEX replay_hour_running ON replay_hour (holder, lease_until) WHERE status = 'running';

CREATE TABLE hour_attempt (
    replay_id        uuid        NOT NULL,
    hour             text        NOT NULL,
    number           integer     NOT NULL,
    instance         uuid        NOT NULL,
    claimed_at       timestamptz NOT NULL DEFAULT now(),
    ended_at         timestamptz,
    cause            text,
    failure          text,
    claim_millis     bigint,
    image_millis     bigint,
    jvm_start_millis bigint,
    wait_millis      bigint,
    replay_millis    bigint,
    save_millis      bigint,
    PRIMARY KEY (replay_id, hour, number),
    FOREIGN KEY (replay_id, hour) REFERENCES replay_hour ON DELETE CASCADE
);

CREATE TABLE hour_group (
    replay_id     uuid    NOT NULL,
    hour          text    NOT NULL,
    -- The group's place among the groups of its hour, in the order the engine sent them. A reason's detail can be
    -- longer than an index entry may be, so the detail is not part of the key.
    seq           integer NOT NULL,
    reason_kind   text    NOT NULL,
    reason_detail text    NOT NULL,
    runs          bigint  NOT NULL,
    PRIMARY KEY (replay_id, hour, seq),
    FOREIGN KEY (replay_id, hour) REFERENCES replay_hour ON DELETE CASCADE
);

-- The key is the position, so the report reads one hour at a time in position order by key alone,
-- and saving the same run twice is an error, never a merge.
CREATE TABLE non_match_run (
    replay_id     uuid    NOT NULL,
    hour          text    NOT NULL,
    position_file integer NOT NULL,
    position_row  bigint  NOT NULL,
    run_id        text    NOT NULL,
    reason_kind   text    NOT NULL,
    reason_detail text    NOT NULL,
    differences   jsonb   NOT NULL,
    PRIMARY KEY (replay_id, hour, position_file, position_row),
    FOREIGN KEY (replay_id, hour) REFERENCES replay_hour ON DELETE CASCADE
);

CREATE TABLE image_source (
    image_digest text NOT NULL,
    path         text NOT NULL,
    source       text NOT NULL,
    PRIMARY KEY (image_digest, path)
);

CREATE TABLE handler_description (
    image_digest text        NOT NULL,
    handler      text        NOT NULL,
    description  jsonb       NOT NULL,
    PRIMARY KEY (image_digest, handler)
);

CREATE TABLE speed_test (
    id           uuid        PRIMARY KEY,
    source       text        NOT NULL CHECK (source IN ('warehouse', 's3')),
    hour         text        NOT NULL CHECK (hour ~ '^[0-9]{10}$'),
    status       text        NOT NULL DEFAULT 'running' CHECK (status IN ('running', 'done', 'failed')),
    failure      text,
    lease_until  timestamptz NOT NULL,
    requested_at timestamptz NOT NULL DEFAULT now(),
    finished_at  timestamptz,
    rows         bigint,
    bytes        bigint,
    steps        jsonb
);

CREATE INDEX speed_test_newest ON speed_test (requested_at DESC, id);

CREATE TABLE instance (
    id              uuid        PRIMARY KEY,
    lease_until     timestamptz NOT NULL,
    hours_in_flight integer     NOT NULL
);
