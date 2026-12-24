#!/usr/bin/env bash
# Builds the three sample handler images and pushes them, the way a CI job of a handler repository would:
#   sample-handler-v1 as PR-1, sample-handler-v2 as PR-2, sample-handler-v2-approved as PR-3,
# each also under a commit of its own. The pushed tags are printed, one line per image.
#   scripts/build-sample-images.sh [registry url] [repository]
# The default registry is the playground's as the host sees it. The tool reaches the same registry as registry:5000,
# and finds the same images there: a tag names a digest, whatever address it was pushed through.
set -euo pipefail
cd "$(dirname "$0")/.."

registry="${1:-${REGISTRY_URL:-http://localhost:${REGISTRY_PORT:-5050}}}"
repository="${2:-${REGISTRY_REPOSITORY:-replay/sample-handler}}"

# sbt echoes each command line with its whole class path; everything else it says is kept.
sbt -batch "image-build/pushSampleImages $registry $repository" | grep -v '^\[info\] running (fork) '
