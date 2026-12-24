#!/bin/sh
# Creates the bucket of recorded runs and its two users: the tool's, which can only read, and the mock data
# loader's, which can also write. Every step can be repeated, so the job runs on each start of the stack.
set -eu

mc alias set playground http://minio:9000 "$MINIO_ROOT_USER" "$MINIO_ROOT_PASSWORD"
mc mb --ignore-existing playground/recordings

mc admin policy create playground read-recordings /init/read-recordings.json
mc admin user add playground "$TOOL_ACCESS_KEY" "$TOOL_SECRET_KEY"
mc admin policy attach playground read-recordings --user "$TOOL_ACCESS_KEY"

mc admin policy create playground write-recordings /init/write-recordings.json
mc admin user add playground "$LOADER_ACCESS_KEY" "$LOADER_SECRET_KEY"
mc admin policy attach playground write-recordings --user "$LOADER_ACCESS_KEY"
