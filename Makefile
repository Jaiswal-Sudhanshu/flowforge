.PHONY: build test verify style-check infra-up infra-down ui-install ui-build ui-dev

build:
	mvn -B -DskipTests compile

test:
	mvn -B test

verify:
	mvn -B verify

style-check:
	mvn -B checkstyle:check

infra-up:
	docker compose -f infra/docker-compose.yml up -d

infra-down:
	docker compose -f infra/docker-compose.yml down -v

ui-install:
	cd flowforge-ui && npm ci

ui-build:
	cd flowforge-ui && npm run build

ui-dev:
	cd flowforge-ui && npm run dev
