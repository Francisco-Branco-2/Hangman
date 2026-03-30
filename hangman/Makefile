# ─────────────────────────────────────────────────────────────────────────────
#  Hangman Multiplayer — Makefile
#  Sistemas Distribuídos
# ─────────────────────────────────────────────────────────────────────────────

SRC_DIR   = src
BIN_DIR   = bin
PORT      = 12345
HOST      = localhost

SOURCES = \
	$(SRC_DIR)/common/Protocol.java \
	$(SRC_DIR)/common/WordBank.java \
	$(SRC_DIR)/server/GameState.java \
	$(SRC_DIR)/server/PlayerHandler.java \
	$(SRC_DIR)/server/GameSession.java \
	$(SRC_DIR)/server/HangmanServer.java \
	$(SRC_DIR)/client/HangmanClient.java

.PHONY: all compile server client clean

all: compile

## Compile all source files into bin/
compile:
	@mkdir -p $(BIN_DIR)
	javac -sourcepath $(SRC_DIR) -d $(BIN_DIR) $(SOURCES)
	@echo "✔  Compilation successful. Binaries in $(BIN_DIR)/"

## Start the server (optionally: make server PORT=9999)
server: compile
	java -cp $(BIN_DIR) server.HangmanServer $(PORT)

## Start a client (optionally: make client HOST=192.168.1.1 PORT=9999)
client: compile
	java -cp $(BIN_DIR) client.HangmanClient $(HOST) $(PORT)

## Remove compiled binaries
clean:
	rm -rf $(BIN_DIR)
	@echo "✔  Cleaned."
