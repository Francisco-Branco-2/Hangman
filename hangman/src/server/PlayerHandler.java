package server;

import common.Protocol;

import java.io.*;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * PlayerHandler manages all I/O for a single connected client socket.
 *
 * Elimination model:
 *   A player can be in one of three states:
 *     ACTIVE      — connected and participating normally
 *     ELIMINATED  — guessed a word incorrectly; becomes a spectator.
 *                   Still receives all broadcasts (ROUND, STATE, INFO, END)
 *                   but waitForRoundGuess() returns empty immediately.
 *     INACTIVE    — socket was lost/closed.
 *
 * The distinction between eliminated and inactive matters:
 *   - An eliminated player is still connected and watching.
 *   - An inactive player's connection is gone.
 *   Both return empty guesses, but their status affects game-over logic.
 */
public class PlayerHandler {

    private final int            playerId;
    private final Socket         socket;
    private final BufferedReader reader;
    private final PrintWriter    writer;

    private volatile String  currentGuess = null;
    private volatile boolean active       = true;
    private volatile boolean eliminated   = false;

    public PlayerHandler(int playerId, Socket socket) throws IOException {
        this.playerId = playerId;
        this.socket   = socket;
        this.reader   = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        this.writer   = new PrintWriter(new OutputStreamWriter(socket.getOutputStream()), true);
    }

    // ── Outbound protocol messages ────────────────────────────────────────────

    /** WELCOME <id> <totalPlayers> */
    public void sendWelcome(int totalPlayers) {
        send(Protocol.WELCOME + " " + playerId + " " + totalPlayers);
    }

    /** START <mask> <attempts> <roundTimeoutMs> */
    public void sendStart(GameState state) {
        send(Protocol.START
                + " " + state.getMask()
                + " " + state.getAttemptsLeft()
                + " " + Protocol.ROUND_TIMEOUT_MS);
    }

    /** ROUND <k> <mask> <attempts> <usedLetters> */
    public void sendRound(int roundNumber, GameState state) {
        send(Protocol.ROUND
                + " " + roundNumber
                + " " + state.getMask()
                + " " + state.getAttemptsLeft()
                + " " + state.getUsedLetters());
    }

    /** STATE <mask> <attempts> <usedLetters> */
    public void sendState(GameState state) {
        send(Protocol.STATE
                + " " + state.getMask()
                + " " + state.getAttemptsLeft()
                + " " + state.getUsedLetters());
    }

    /** INFO <text> — informational broadcast (what others did this round). */
    public void sendInfo(String text) {
        send(Protocol.INFO + " " + text);
    }

    /**
     * ELIMINATED <eliminatedId> <wrongWord>
     * Sent to ALL players (including the eliminated one) so every client can
     * display the elimination event.
     */
    public void sendEliminated(int eliminatedId, String wrongWord) {
        send(Protocol.ELIMINATED + " " + eliminatedId + " " + wrongWord);
    }

    /** END WIN <winnerIds> <word> */
    public void sendEndWin(String winnerIds, String word) {
        send(Protocol.END + " " + Protocol.WIN + " " + winnerIds + " " + word);
    }

    /** END LOSE <word> */
    public void sendEndLose(String word) {
        send(Protocol.END + " " + Protocol.LOSE + " " + word);
    }

    /** FULL — sent immediately before closing a rejected connection. */
    public void sendFullAndClose() {
        send(Protocol.FULL);
        close();
    }

    // ── Round input ───────────────────────────────────────────────────────────

    /**
     * Waits for a GUESS from this player within the given deadline.
     *
     * Eliminated players immediately return empty string — they are spectators
     * and must not block the round or submit guesses.
     *
     * Disconnected (inactive) players also return empty string.
     *
     * @param timeoutMs round deadline in milliseconds
     */
    public void waitForRoundGuess(long timeoutMs) {
        // Eliminated or inactive players don't participate
        if (eliminated || !active) {
            currentGuess = Protocol.EMPTY_GUESS;
            return;
        }

        currentGuess = Protocol.EMPTY_GUESS;

        try {
            socket.setSoTimeout((int) timeoutMs);
            String line = reader.readLine();

            if (line != null && line.startsWith(Protocol.GUESS + " ")) {
                currentGuess = line.substring(Protocol.GUESS.length() + 1).trim();
            }

        } catch (SocketTimeoutException e) {
            System.out.printf("[Player %d] Timeout — sem resposta na ronda.%n", playerId);
        } catch (IOException e) {
            System.out.printf("[Player %d] Ligação perdida: %s%n", playerId, e.getMessage());
            active = false;
        }
    }

    /** Returns the guess from the last waitForRoundGuess() call. */
    public String getCurrentGuess() {
        return currentGuess;
    }

    // ── State management ──────────────────────────────────────────────────────

    /**
     * Marks this player as eliminated.
     * An eliminated player is still connected (receives broadcasts) but cannot
     * submit guesses. Their guess slot is always treated as empty.
     */
    public void eliminate() {
        this.eliminated = true;
        System.out.printf("[Player %d] ELIMINADO por palavra errada.%n", playerId);
    }

    public boolean isEliminated() { return eliminated; }

    public int     getPlayerId()  { return playerId; }
    public boolean isActive()     { return active; }

    /**
     * Returns true if this player can still participate in the game:
     * connected AND not eliminated.
     */
    public boolean canPlay() {
        return active && !eliminated;
    }

    // ── Internal ──────────────────────────────────────────────────────────────

    private void send(String message) {
        if (active) {
            writer.println(message);
            System.out.printf("[Server→P%d] %s%n", playerId, message);
        }
    }

    public void close() {
        active = false;
        try { socket.close(); } catch (IOException ignored) {}
    }
}
