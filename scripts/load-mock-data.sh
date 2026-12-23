#!/usr/bin/env bash
# Loads mock recorded runs into the compose playground: the export into MinIO and the same rows into MySQL.
# Any option of the loader may follow and replaces the default given here, for example:
#   scripts/load-mock-data.sh --from 2026120100 --to 2026120102 --peak 50000 --skip-warehouse
set -euo pipefail
cd "$(dirname "$0")/.."

# The loader's own users: one that may write the bucket, which the tool's user may not, and one that may write the
# warehouse table.
export MOCK_DATA_BUCKET_ACCESS_KEY="${MOCK_DATA_BUCKET_ACCESS_KEY:-mock-data-loader}"
export MOCK_DATA_BUCKET_SECRET_KEY="${MOCK_DATA_BUCKET_SECRET_KEY:-mock-data-loader-secret}"
export MOCK_DATA_WAREHOUSE_PASSWORD="${MOCK_DATA_WAREHOUSE_PASSWORD:-mock-data-loader-secret}"

mkdir -p .playground

exec sbt -batch "mock-data/run \
  --seed 42 --from 2026120100 --to 2026120323 --peak 2000 \
  --bucket-endpoint http://localhost:9000 --bucket-name recordings --bucket-prefix runs \
  --warehouse-url jdbc:mysql://localhost:3306/warehouse --warehouse-user mock-data-loader \
  --planted .playground/planted.json \
  $*"
