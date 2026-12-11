# Developer task runner. Run `make` (or `make help`) to
# list the available targets.

.DEFAULT_GOAL := help

# Canonical environment, loaded for every target.
# A missing .env file is not an error.
ifneq (,$(wildcard .env))
include .env
export
endif

# Local overrides, loaded only for dev/test targets so that
# deploy/release targets see the canonical .env values only.
# Sequential include means later assignments win.
DEV_TARGETS := dev test check infra-up infra-down worker frontend app-up app-down
GOALS := $(or $(MAKECMDGOALS),$(.DEFAULT_GOAL))
ifneq (,$(filter $(DEV_TARGETS),$(GOALS)))
ifneq (,$(wildcard .env.local))
include .env.local
export
endif
endif

MVNW := ./mvnw
COMPOSE ?= docker compose
# Spring profiles for the worker and the frontend (e.g. `make worker PROFILES=cloud`).
PROFILES ?=
# Both apps run from the repository root, so a Casper worktree's generated
# config/application-default.yaml (remapped ports) overrides their classpath
# config when no profile is active.
RUN_ARGS := -Dspring-boot.run.workingDirectory=$(CURDIR) $(if $(PROFILES),-Dspring-boot.run.profiles=$(PROFILES))

##@ Infra

.PHONY: infra-up
infra-up: ## Start the Temporal dev server (Compose) and wait until it is healthy
	$(COMPOSE) up -d --wait temporal

.PHONY: infra-down
infra-down: ## Stop and remove every container, Temporal included (wipes every booking)
	$(COMPOSE) down
	@scripts/casper-info.sh clear

##@ Demo

# Start extra workers one after the other: each `make worker` runs Maven on
# the same booking-worker/target directory, and two runs compiling at the
# same instant break each other's build.
.PHONY: worker
worker: install-api ## Run a booking worker (Ctrl+C stops it; run again in another terminal for one more)
	$(MVNW) -q -pl booking-worker spring-boot:run $(RUN_ARGS)

.PHONY: frontend
frontend: install-api ## Run the booking UI (http://localhost:8080 by default)
	$(MVNW) -q -pl booking-frontend spring-boot:run $(RUN_ARGS)

##@ Develop

.PHONY: dev
dev: infra-up install-api ## Start Temporal only, then run worker and frontend on the host (DevTools restart)
	# Stop the containerized apps of `make app-up`, if any: they would bind the
	# frontend's host port and poll the task queue alongside the host-run apps.
	# Temporal keeps running, and with it every booking.
	$(COMPOSE) stop worker frontend
	@scripts/casper-info.sh publish
	# Trap reaps the whole process group (kill 0) on exit or signal, so no
	# orphaned processes survive Ctrl-C or a child crash.
	@trap 'kill 0' EXIT INT TERM; \
		( $(MVNW) -q -pl booking-worker spring-boot:run $(RUN_ARGS); kill 0 ) & \
		( $(MVNW) -q -pl booking-frontend spring-boot:run $(RUN_ARGS); kill 0 ) & \
		wait

##@ Stack

# --wait returns once every service is ready: healthy when it declares a
# healthcheck (all of them here), running otherwise.
.PHONY: app-up
app-up: ## Build and start the whole demo in containers: Temporal, 3 workers, frontend
	@scripts/casper-info.sh publish
	$(COMPOSE) up -d --build --wait

.PHONY: app-down
app-down: ## Tear down the whole demo (removes containers and network, wipes every booking)
	$(COMPOSE) down
	@scripts/casper-info.sh clear

##@ Quality

.PHONY: test
test: ## Run the test suite (no Temporal server needed)
	$(MVNW) -q test

.PHONY: check
check: ## Run the tests and package the jars (mvn verify)
	$(MVNW) -q verify

##@ Build

.PHONY: build
build: ## Build the worker and frontend jars
	$(MVNW) -q -DskipTests package

##@ Helpers

# The apps depend on booking-api: install it in the local repository so
# `spring-boot:run` on a single module can resolve it.
.PHONY: install-api
install-api:
	@$(MVNW) -q -DskipTests -pl booking-api -am install

.PHONY: help
help: ## Show this help
	@awk 'BEGIN {FS = ":.*##"; printf "Usage: make \033[36m<target>\033[0m\n"} \
		/^[a-zA-Z_-]+:.*?##/ { printf "  \033[36m%-15s\033[0m %s\n", $$1, $$2 } \
		/^##@/ { printf "\n\033[1m%s\033[0m\n", substr($$0, 5) }' $(firstword $(MAKEFILE_LIST))
