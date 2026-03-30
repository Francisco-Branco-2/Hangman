package server;

import common.Protocol;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * GameState holds all mutable state shared across player threads during a game.
 *
 * Every public method that reads or writes shared state is {@code synchronized},
 * preventing data races without requiring external locking.
 *
 * Key fix: consumeAttempt() allows decrementing attempts without polluting
 * the usedLetters set (previously a '*' hack was used, which sent garbage
 * to clients).
 */
public class GameState {

    private final String secretWord;           // lower-case
    private final char[] mask;                 // '_' = hidden
    private final Set<Character> usedLetters;  // insertion-ordered

    private int attemptsLeft;
    private boolean finished;

    public GameState(String secretWord) {
        this.secretWord  = secretWord.toLowerCase();
        this.mask        = new char[secretWord.length()];
        this.usedLetters = new LinkedHashSet<>();
        this.attemptsLeft = Protocol.MAX_ATTEMPTS;
        this.finished    = false;

        for (int i = 0; i < mask.length; i++) {
            mask[i] = '_';
        }
    }

    // ── Guess processing ──────────────────────────────────────────────────────

    /**
     * Processes a single-letter guess.
     *
     * <ul>
     *   <li>Duplicate letters are idempotent — no penalty, no progress.</li>
     *   <li>A hit reveals all positions of the letter in the mask.</li>
     *   <li>A miss decrements {@code attemptsLeft} by 1.</li>
     * </ul>
     *
     * @return {@code true} if the letter was found in the word (hit)
     */
    public synchronized boolean guessLetter(char letter) {
        char lower = Character.toLowerCase(letter);

        // Idempotent: duplicate guess has no effect
        if (usedLetters.contains(lower)) {
            return false;
        }

        usedLetters.add(lower);
        boolean hit = false;

        for (int i = 0; i < secretWord.length(); i++) {
            if (secretWord.charAt(i) == lower) {
                mask[i] = lower;
                hit = true;
            }
        }

        if (!hit) {
            attemptsLeft--;
        }

        return hit;
    }

    /**
     * Processes a full-word guess.
     * Correct: reveals the full mask. Wrong: decrements {@code attemptsLeft}.
     *
     * @return {@code true} if the word matches the secret word
     */
    public synchronized boolean guessWord(String word) {
        if (secretWord.equalsIgnoreCase(word)) {
            for (int i = 0; i < secretWord.length(); i++) {
                mask[i] = secretWord.charAt(i);
            }
            return true;
        }
        attemptsLeft--;
        return false;
    }

    /**
     * Explicitly consumes one attempt without modifying usedLetters.
     *
     * Used when all players time out in a round — avoids the previous
     * workaround of calling guessLetter('*'), which polluted usedLetters
     * and sent junk characters to clients.
     */
    public synchronized void consumeAttempt() {
        if (attemptsLeft > 0) {
            attemptsLeft--;
        }
    }

    // ── State queries ─────────────────────────────────────────────────────────

    /** {@code true} when every character in the mask has been revealed. */
    public synchronized boolean isWordRevealed() {
        for (char c : mask) {
            if (c == '_') return false;
        }
        return true;
    }

    /** {@code true} when no attempts remain. */
    public synchronized boolean isOutOfAttempts() {
        return attemptsLeft <= 0;
    }

    // ── Accessors ─────────────────────────────────────────────────────────────

    public synchronized String getMask() {
        return new String(mask);
    }

    public synchronized int getAttemptsLeft() {
        return attemptsLeft;
    }

    /**
     * Returns a comma-separated list of guessed letters, or "-" if none.
     */
    public synchronized String getUsedLetters() {
        if (usedLetters.isEmpty()) return "-";
        StringBuilder sb = new StringBuilder();
        for (char c : usedLetters) {
            sb.append(c).append(',');
        }
        return sb.deleteCharAt(sb.length() - 1).toString();
    }

    /** Returns the number of letters in the word. */
    public int getWordLength() {
        return secretWord.length();
    }

    public String getSecretWord() {
        return secretWord;
    }

    public synchronized boolean isFinished() {
        return finished;
    }

    public synchronized void setFinished(boolean b) {
        this.finished = b;
    }
}
