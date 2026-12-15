CWD = $(shell pwd)

POM = -f pom.xml
# Maven Clean Install Skip ; skip tests, javadoc, scaladoc, etc
MS = mvn -DskipTests -Dmaven.javadoc.skip=true -Dskip
MCIS = $(MS) clean install
MCCS = $(MS) clean compile

.PHONY: help build install test

.ONESHELL:
help:   ## Show these help instructions
	@sed -rn 's/^([a-zA-Z_-]+):.*?## (.*)$$/"\1" "\2"/p' < $(MAKEFILE_LIST) | xargs printf "make %-20s# %s\n"

build: ## Compile all modules (skip tests)
	$(MCCS) $(POM) package $(ARGS)

install: ## Install all modules to the local repository (skip tests)
	$(MCIS) $(POM) $(ARGS)

test: ## Run full build including tests
	mvn clean install $(POM) $(ARGS)