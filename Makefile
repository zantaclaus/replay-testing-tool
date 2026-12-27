# The playground and the tests. `make help` lists the targets.

# A target here is a sequence: up, then images, then data.
.NOTPARALLEL:

.PHONY: help up down reset images data demo test test-kit-consumers test-volume test-volume-finalize \
	test-volume-replay bench docker

help:
	@echo "make up                    build the tool's image and start the playground"
	@echo "make down                  stop it and keep its data"
	@echo "make reset                 stop it and delete its data"
	@echo "make images                push the sample handler images PR-1 (v1), PR-2 (v2), PR-3 (v2-approved)"
	@echo "make data                  load 3 days of mock recorded runs into the bucket and the warehouse"
	@echo "make demo                  up, images and data"
	@echo "make test                  format check, Scala tests, kit consumers, web checks, end-to-end tests"
	@echo "make test-kit-consumers    publish the kit to target/kit-repo, then build and test kit-consumers/ (sbt, Gradle)"
	@echo "make test-volume           both volume tests below"
	@echo "make test-volume-finalize  the report of a 7-day replay with 1.68 million stored non-Match runs"
	@echo "make test-volume-replay    a 3-day replay at 50,000 runs in a busy hour"
	@echo "make bench                 an hour of about 50,000 runs at 1, 2, 4 and 8 lanes, into docs/measurements.md"
	@echo
	@echo "The end-to-end tests, the volume replay and the bench start a stack of their own (project replay-e2e),"
	@echo "from nothing, beside the playground. Its host ports are in e2e/src/stack/stack.ts."
	@echo "The volume replay and the bench give that stack 8 CPUs, the cores of the targets: E2E_CPUS names another number."

up:
	scripts/up.sh

down:
	docker compose down

reset:
	docker compose down --volumes

images:
	scripts/build-sample-images.sh

data:
	scripts/load-mock-data.sh

demo: up images data
	@echo
	@echo "Open http://localhost:8081/replays/new, pick PR-2 and the hours 2026-12-01 09:00 to 11:00, and start the replay."

test: docker
	sbt -batch scalafmtCheckAll scalafmtSbtCheck test
	$(MAKE) test-kit-consumers
	npm --prefix web ci
	npm --prefix web run lint
	npm --prefix web run typecheck
	npm --prefix web test
	npm --prefix web run build
	npm --prefix e2e ci
	npm --prefix e2e run lint
	npm --prefix e2e run typecheck
	npm --prefix e2e exec playwright install chromium
	npm --prefix e2e test
	@echo
	@echo "Not run, because they take minutes and gigabytes: the volume tests."
	@echo "  make test-volume-finalize   the report of a 7-day replay with 1.68 million stored non-Match runs"
	@echo "  make test-volume-replay     a 3-day replay at 50,000 runs in a busy hour"

# The kit as a handler repository gets it: two published jars, and builds that know nothing else of this one. Each is
# complete, to be copied, so both hold the sources; the first line fails when the two copies differ.
test-kit-consumers:
	diff -r kit-consumers/sbt/src kit-consumers/gradle/src
	sbt -batch publishKit
	cd kit-consumers/sbt && sbt -batch test
	cd kit-consumers/gradle && ./gradlew --no-daemon test

test-volume: test-volume-finalize test-volume-replay

test-volume-finalize: docker
	sbt -batch 'set tool / Test / javaOptions ++= Seq("-Xmx512m", "-Dreplay.volume=true")' \
	  'tool/testOnly replay.tool.report.FinalizeVolumeSpec'

test-volume-replay: docker
	npm --prefix web ci
	npm --prefix e2e ci
	npm --prefix e2e run test:volume

bench: docker
	npm --prefix web ci
	npm --prefix e2e ci
	npm --prefix e2e run bench

docker:
	@docker info >/dev/null 2>&1 || { echo "Docker is not running: the tests need it. Start it (colima start, or Docker Desktop)." >&2; exit 1; }
