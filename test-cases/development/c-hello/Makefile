CC = gcc
CPPFLAGS = -Iinclude
CFLAGS = -std=c11 -Wall -Wextra -Wpedantic -O2
BUILD_DIR = build
TARGET = $(BUILD_DIR)/hello
SOURCES = src/main.c src/hello.c

.PHONY: all run clean

all: $(TARGET)

$(TARGET): $(SOURCES) include/hello.h
	mkdir -p $(BUILD_DIR)
	$(CC) $(CPPFLAGS) $(CFLAGS) $(SOURCES) -o $@

run: $(TARGET)
	./$(TARGET)

clean:
	rm -f $(TARGET)
	@if [ -d $(BUILD_DIR) ]; then rmdir $(BUILD_DIR); fi
