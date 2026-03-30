package server;

import common.Protocol;
import common.WordBank;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/**
 * GameSession orchestrates a complete Hangman game session.
 *
 * ── Elimination rule (new) ──────────────────────────────────────────────────
 * When a player guesses a full word incorrectly, they are eliminated instantly:
 *   - They become a spectator: still connected and receive all broadcasts,
 *     but their guess slot is always empty (waitForRoundGuess returns immediately).
 *   - No shared attempt is consumed for a wrong word guess — elimination IS
 *     the penalty.
 *   - If ALL players are eliminated, the game ends immediately in LOSE.
 *   - If only some are eliminated, the remaining active players continue.
 *
 * ── Letter guess rules (unchanged) ─────────────────────────────────────────
 *   - Any active player can guess a letter.
 *   - A wrong letter consumes one shared attempt.
 *   - A correct letter reveals all its positions in the mask.
 *   - Duplicate letters are idempotent (no penalty, no progress).
 *
 * ── Win conditions ──────────────────────────────────────────────────────────
 *   - One or more active players guess the correct word in the same round → WIN.
 *   - The mask is fully revealed through letter guesses → WIN for all remaining
 *     active players.
 *
 * ── Loss conditions ─────────────────────────────────────────────────────────
 *   - Shared attempts reach zero.
 *   - All players are eliminated (wrong word guesses).
 *
 * ── Synchronisation ─────────────────────────────────────────────────────────
 *   - Game loop: single-threaded (GameSession thread).
 *   - Per-round guess collection: parallel via ExecutorService so every active
 *     player gets the full ROUND_TIMEOUT_MS window simultaneously.
 *   - GameState: all public methods are synchronized.
 */
public class GameSession implements Runnable {

    private final List<PlayerHandler> players;   // all players, including eliminated
    private final GameState           gameState;

    public GameSession(List<PlayerHandler> players) {
        this.players   = new ArrayList<>(players);
        this.gameState = new GameState(WordBank.pickRandom());

        System.out.println("╔══════════════════════════════════╗");
        System.out.println("║        NOVA SESSÃO DE JOGO       ║");
        System.out.println("╠══════════════════════════════════╣");
        System.out.printf ("║  Palavra secreta : %-14s ║%n", gameState.getSecretWord());
        System.out.printf ("║  Jogadores       : %-14d ║%n", players.size());
        System.out.println("╚══════════════════════════════════╝");
    }

    // ── Runnable ──────────────────────────────────────────────────────────────

    @Override
    public void run() {
        broadcastStart();
        runGameLoop();
    }

    // ── Game loop ─────────────────────────────────────────────────────────────

    private void runGameLoop() {
        int round = 1;

        while (true) {

            // ── Check if game is already over before starting a new round ──
            if (gameState.isOutOfAttempts()) {
                broadcastLoss("Tentativas esgotadas.");
                return;
            }
            if (gameState.isWordRevealed()) {
                broadcastWin(activePlayers());
                return;
            }
            if (activePlayers().isEmpty()) {
                broadcastLoss("Todos os jogadores foram eliminados.");
                return;
            }

            // ── Broadcast round start to ALL (active + spectators) ─────────
            broadcastRound(round);

            // ── Collect guesses from active players in parallel ─────────────
            // Eliminated players' waitForRoundGuess() returns instantly.
            List<String> guesses = collectGuessesInParallel();

            // ── Apply guesses; get list of this-round word winners ──────────
            List<PlayerHandler> roundWinners = applyGuessesAndBroadcastInfo(guesses);

            // ── Broadcast updated state to ALL ─────────────────────────────
            broadcastState();

            // ── Terminal condition checks ───────────────────────────────────

            if (!roundWinners.isEmpty()) {
                broadcastWin(roundWinners);
                return;
            }

            if (gameState.isWordRevealed()) {
                broadcastWin(activePlayers());
                return;
            }

            if (gameState.isOutOfAttempts()) {
                broadcastLoss("Tentativas esgotadas.");
                return;
            }

            if (activePlayers().isEmpty()) {
                broadcastLoss("Todos os jogadores foram eliminados.");
                return;
            }

            round++;
        }
    }

    // ── Parallel guess collection ─────────────────────────────────────────────

    /**
     * Collects one guess per player in parallel.
     *
     * Active players block in waitForRoundGuess() up to ROUND_TIMEOUT_MS.
     * Eliminated players return empty immediately (no blocking).
     *
     * The ExecutorService has one thread per player so active players run truly
     * concurrently and all share the full timeout window.
     */
    private List<String> collectGuessesInParallel() {
        ExecutorService   executor = Executors.newFixedThreadPool(players.size());
        List<Future<?>>   futures  = new ArrayList<>();

        for (PlayerHandler player : players) {
            futures.add(executor.submit(() ->
                    player.waitForRoundGuess(Protocol.ROUND_TIMEOUT_MS)));
        }

        for (Future<?> f : futures) {
            try {
                f.get(Protocol.ROUND_TIMEOUT_MS + 3_000L, TimeUnit.MILLISECONDS);
            } catch (TimeoutException | InterruptedException | ExecutionException ignored) {
                // Socket timeout already handled inside waitForRoundGuess()
            }
        }

        executor.shutdownNow();

        return players.stream()
                .map(PlayerHandler::getCurrentGuess)
                .collect(Collectors.toList());
    }

    // ── Guess application ─────────────────────────────────────────────────────

    /**
     * Applies each player's guess to the shared GameState, handling the
     * elimination rule for wrong word guesses.
     *
     * Processing per player:
     *   - Already eliminated → skip (guess is empty anyway).
     *   - Empty / timed-out  → skip; broadcast notice.
     *   - Single letter      → guessLetter(): hit or miss (shared attempt).
     *   - Full word (correct)→ mark as round winner; reveal mask.
     *   - Full word (wrong)  → ELIMINATE player instantly; broadcast event.
     *
     * After all guesses:
     *   - If every active player timed out this round → consumeAttempt().
     *
     * @param guesses parallel-indexed list of guess strings from players
     * @return list of PlayerHandlers that correctly guessed the word this round
     */
    private List<PlayerHandler> applyGuessesAndBroadcastInfo(List<String> guesses) {
        List<PlayerHandler> roundWinners = new ArrayList<>();

        // Snapshot which players were active AT THE START of this round,
        // before any eliminations that happen during processing.
        // This is used to correctly detect the "all timed out" penalty.
        List<Integer> activeIndicesAtStart = new ArrayList<>();
        for (int i = 0; i < players.size(); i++) {
            if (players.get(i).canPlay()) activeIndicesAtStart.add(i);
        }

        for (int i = 0; i < players.size(); i++) {
            PlayerHandler player = players.get(i);
            String        guess  = guesses.get(i);
            int           pid    = player.getPlayerId();

            // ── Skip spectators (already eliminated before this round) ─────
            if (player.isEliminated()) {
                continue;
            }

            System.out.printf("[Sessão] Jogador %d jogou: \"%s\"%n", pid, guess);

            // ── Empty / timed-out guess ───────────────────────────────────
            if (guess == null || guess.isEmpty()) {
                broadcastInfo(String.format("⏰  Jogador %d não respondeu a tempo.", pid));
                continue;
            }

            if (guess.length() == 1) {
                // ── Letter guess ──────────────────────────────────────────
                char    letter = guess.charAt(0);
                boolean hit    = gameState.guessLetter(letter);

                if (hit) {
                    broadcastInfo(String.format(
                            "✅  Jogador %d propôs '%s' — LETRA CERTA!",
                            pid, Character.toUpperCase(letter)));
                } else {
                    broadcastInfo(String.format(
                            "❌  Jogador %d propôs '%s' — letra não existe na palavra.",
                            pid, Character.toUpperCase(letter)));
                }

            } else {
                // ── Full-word guess ───────────────────────────────────────
                boolean correct = gameState.guessWord(guess);

                if (correct) {
                    broadcastInfo(String.format(
                            "🎉  Jogador %d adivinhou a palavra '%s' — CORRETO!",
                            pid, guess.toUpperCase()));
                    roundWinners.add(player);

                } else {
                    // ── ELIMINATION — wrong word guess ────────────────────
                    // The player loses instantly; NO shared attempt is consumed.
                    player.eliminate();
                    broadcastEliminated(pid, guess);
                    broadcastInfo(String.format(
                            "💀  Jogador %d errou a palavra '%s' e foi ELIMINADO!",
                            pid, guess.toUpperCase()));
                }
            }
        }

        // ── Penalise if ALL active players (at start of round) timed out ──
        boolean allTimedOut = activeIndicesAtStart.stream()
                .allMatch(i -> { String g = guesses.get(i); return g == null || g.isEmpty(); });

        if (!activeIndicesAtStart.isEmpty() && allTimedOut) {
            gameState.consumeAttempt();
            broadcastInfo("⚠️  Nenhum jogador ativo respondeu — uma tentativa consumida!");
        }

        return roundWinners;
    }

    // ── Broadcasts ────────────────────────────────────────────────────────────

    /** Sends START to all players. */
    private void broadcastStart() {
        for (PlayerHandler p : players) p.sendStart(gameState);
    }

    /** Sends ROUND to all players (active + spectators see the board). */
    private void broadcastRound(int round) {
        for (PlayerHandler p : players) p.sendRound(round, gameState);
    }

    /** Sends STATE to all players. */
    private void broadcastState() {
        for (PlayerHandler p : players) p.sendState(gameState);
    }

    /** Sends INFO text to all players. */
    private void broadcastInfo(String text) {
        for (PlayerHandler p : players) p.sendInfo(text);
    }

    /**
     * Sends ELIMINATED to all players so every client can render the event.
     * The eliminated player themselves also receives it to trigger their
     * "you have been eliminated" screen.
     */
    private void broadcastEliminated(int eliminatedId, String wrongWord) {
        for (PlayerHandler p : players) {
            p.sendEliminated(eliminatedId, wrongWord.toUpperCase());
        }
    }

    /**
     * Sends END WIN to all players and closes all connections.
     *
     * @param winners list of PlayerHandlers that won (may be a subset of all players)
     */
    private void broadcastWin(List<PlayerHandler> winners) {
        String ids = winners.stream()
                .map(p -> String.valueOf(p.getPlayerId()))
                .collect(Collectors.joining(","));

        System.out.printf("[Sessão] FIM — VITÓRIA dos jogadores [%s]  palavra=%s%n",
                ids, gameState.getSecretWord());

        for (PlayerHandler p : players) {
            p.sendEndWin(ids, gameState.getSecretWord());
            p.close();
        }
        gameState.setFinished(true);
    }

    /** Sends END LOSE to all players and closes all connections. */
    private void broadcastLoss(String reason) {
        System.out.printf("[Sessão] FIM — DERROTA (%s)  palavra=%s%n",
                reason, gameState.getSecretWord());

        for (PlayerHandler p : players) {
            p.sendEndLose(gameState.getSecretWord());
            p.close();
        }
        gameState.setFinished(true);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /** Returns all players who can still play (connected and not eliminated). */
    private List<PlayerHandler> activePlayers() {
        return players.stream()
                .filter(PlayerHandler::canPlay)
                .collect(Collectors.toList());
    }
}
