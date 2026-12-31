RUN = docker compose run --rm dev

# The jar for your mods folder ends up in build/libs/.
build: deps
	$(RUN) ./gradlew --no-daemon build

test: deps
	$(RUN) sh -c 'cd server && npm test'
	$(RUN) scripts/client-test.sh

deps:
	./scripts/fetch-baritone.sh
	$(RUN) sh -c 'cd server && npm ci --no-fund --no-audit'

.PHONY: build test deps
