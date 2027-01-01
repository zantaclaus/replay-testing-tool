#!/usr/bin/env bash
# Loads mock recorded runs into the compose playground: the export into MinIO and the same rows into MySQL.
# The defaults load 3 days of hours from seed 42 with busy hours of about 10,000 runs, some 340,000 runs in all, in
# under a minute. Any option of the loader may follow and replaces the default given here, for example the volume
# profile of 50,000 runs in a busy hour, or a few hours only:
#   scripts/load-mock-data.sh --peak 50000
#   scripts/load-mock-data.sh --from 2026120100 --to 2026120102 --skip-warehouse
# What was planted, and what each replay will report for it, is written to .playground/planted.json.
set -euo pipefail
cd "$(dirname "$0")/.."

# The loader's own users: one that may write the bucket, which the tool's user may not, and one that may write the
# warehouse table.
export MOCK_DATA_BUCKET_ACCESS_KEY="${MOCK_DATA_BUCKET_ACCESS_KEY:-mock-data-loader}"
export MOCK_DATA_BUCKET_SECRET_KEY="${MOCK_DATA_BUCKET_SECRET_KEY:-mock-data-loader-secret}"
export MOCK_DATA_WAREHOUSE_PASSWORD="${MOCK_DATA_WAREHOUSE_PASSWORD:-mock-data-loader-secret}"

mkdir -p .playground

# Gradle takes the loader's options as one string and splits it at spaces outside quotes, so each option given here goes
# in quoted: a --planted path with a space in it stays one argument. Gradle knows no escape, so a double quote goes
# in single quotes of its own.
quoted_double_quote="\"'\"'\""
given=""
for argument in "$@"; do
  given="$given \"${argument//\"/$quoted_double_quote}\""
done

exec ./gradlew :mock-data:run --args="\
  --seed 42 --from 2026120100 --to 2026120323 --peak 10000 \
  --bucket-endpoint http://localhost:${MINIO_PORT:-9000} --bucket-name recordings --bucket-prefix runs \
  --warehouse-url jdbc:mysql://localhost:${MYSQL_PORT:-3306}/warehouse --warehouse-user mock-data-loader \
  --planted .playground/planted.json \
  $given"
