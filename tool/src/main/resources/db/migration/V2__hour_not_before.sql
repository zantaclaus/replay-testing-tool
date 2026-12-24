SET LOCAL lock_timeout = '5s';

-- An hour that was given back to the queue after a failure is not claimed again before this time,
-- so that whatever failed it (a registry, the bucket, an instance) has time to pass. Null: it may be claimed at once.
ALTER TABLE replay_hour ADD COLUMN not_before timestamptz;
