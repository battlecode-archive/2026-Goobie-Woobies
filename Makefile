TEMPLATE_DIR := templates
HELPERS_DIR := helpers
OUTPUT_DIR := src/bot

JINJA_SCRIPT := jinja.py
TEST_SCRIPT := scripts/ABTest.py
DUP_SCRIPT := scripts/duplicate.py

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
	uv run $(TEST_SCRIPT) bot $(BASELINE) --bc_maps 

clone: all
	uv run $(DUP_SCRIPT) bot $(BASELINE)

zip: all
	./gradlew zipForSubmit

clean:
	rm -rf $(OUTPUT_DIR)
