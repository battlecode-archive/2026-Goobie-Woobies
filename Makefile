TEMPLATE_DIR := templates
HELPERS_DIR := helpers
OUTPUT_DIR := src/bot

JINJA_SCRIPT := jinja.py
MODAL_SCRIPT := test/modal_tester.py

TEMPLATES := $(wildcard $(TEMPLATE_DIR)/*.java.jinja2) $(wildcard $(TEMPLATE_DIR)/**/*.java.jinja2)

OUTPUTS := $(patsubst $(TEMPLATE_DIR)/%.java.jinja2, $(OUTPUT_DIR)/%.java, $(TEMPLATES))

HELPER_FILES := $(wildcard $(HELPERS_DIR)/*)

DEPS := $(JINJA_SCRIPT) $(HELPER_FILES)

# Default mode (debug)
MODE := False

# Default target
all: $(OUTPUTS)

# Prod target
prod: MODE := True
prod: $(OUTPUTS)

# Rule to generate .java files
$(OUTPUT_DIR)/%.java: $(TEMPLATE_DIR)/%.java.jinja2 $(DEPS)
	mkdir -p $(dir $@)
	rm -f $@
	uv run $(JINJA_SCRIPT) --input $< --output $@ --prod $(MODE)
	chmod 444 $@

MAP_FILE ?= maps.txt
test: all
	uv run modal run $(MODAL_SCRIPT) --team1=bot --team2=$(BASELINE) --mapfile=$(MAP_FILE)

pullMatches:
	uv run modal volume get battlecode-vol / test/matches --force

clone: all
	sh clone.sh $(BASELINE)

zip: all
	cd java && ./gradlew zipForSubmit

clean:
	rm -rf $(OUTPUT_DIR)
