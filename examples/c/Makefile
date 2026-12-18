# PROVENANCE: our own code (embedding example). Category: GLUE (examples).
# make: builds ./plantuml - make run: runs it (writes demo.svg) - make clean.
# WASMTIME_DIR: an unpacked wasmtime C API (default: the one this repository pins).

WASMTIME_DIR ?= ../../third-party/wasmtime/src/current

CFLAGS   ?= -O2
CPPFLAGS += -I$(WASMTIME_DIR)/include
LDLIBS   += $(WASMTIME_DIR)/lib/libwasmtime.a -lm -lpthread -ldl

.PHONY: all run clean

all: plantuml

plantuml: plantuml.c
	$(CC) $(CPPFLAGS) $(CFLAGS) -o $@ $< $(LDFLAGS) $(LDLIBS)

run: plantuml
	./plantuml

clean:
	rm -f plantuml demo.svg
