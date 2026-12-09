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
DEV_TARGETS := dev test check dev-server worker frontend
GOALS := $(or $(MAKECMDGOALS),$(.DEFAULT_GOAL))
ifneq (,$(filter $(DEV_TARGETS),$(GOALS)))
ifneq (,$(wildcard .env.local))
include .env.local
export
endif
endif

MVNW := ./mvnw
# Spring profiles for the worker and the frontend (e.g. `make worker PROFILES=cloud`).
PROFILES ?=
RUN_ARGS := $(if $(PROFILES),-Dspring-boot.run.profiles=$(PROFILES))

##@ Demo

.PHONY: dev-server
dev-server: ## Start the Temporal dev server (gRPC :7233, UI :8233)
	temporal server start-dev --search-attribute BookingStatus=Keyword

.PHONY: worker
worker: install-api ## Run the booking worker (Ctrl+C to stop it mid-demo)
	$(MVNW) -q -pl booking-worker spring-boot:run $(RUN_ARGS)

.PHONY: frontend
frontend: install-api ## Run the frontend on http://localhost:8080
	$(MVNW) -q -pl booking-frontend spring-boot:run $(RUN_ARGS)

##@ Develop

.PHONY: dev
dev: install-api ## Run dev server, worker and frontend together (DevTools restart)
	# Trap reaps the whole process group (kill 0) on exit or signal, so no
	# orphaned processes survive Ctrl-C or a child crash.
	@trap 'kill 0' EXIT INT TERM; \
		( temporal server start-dev --search-attribute BookingStatus=Keyword; kill 0 ) & \
		( $(MVNW) -q -pl booking-worker spring-boot:run $(RUN_ARGS); kill 0 ) & \
		( $(MVNW) -q -pl booking-frontend spring-boot:run $(RUN_ARGS); kill 0 ) & \
		wait

##@ Quality

.PHONY: test
test: ## Run the test suite (no Temporal server needed)
	$(MVNW) -q test

.PHONY: check
check: ## Run tests and static checks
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
