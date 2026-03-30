package common;

/**
 * Protocol defines all message tokens and ANSI display constants.
 *
 * Server → Client:
 *   WELCOME    <id> <players_total>
 *   START      <mask> <attempts> <round_timeout_ms>
 *   ROUND      <k> <mask> <attempts> <used_letters>
 *   STATE      <mask> <attempts> <used_letters>
 *   INFO       <text...>
 *   ELIMINATED <id> <wrong_word>       — sent to ALL players when one is eliminated
 *   END        WIN <winner_ids_comma> <word>
 *   END        LOSE <word>
 *   FULL
 *
 * Client → Server:
 *   GUESS  <text>
 */
public final class Protocol {

    // ── Server → Client tokens ────────────────────────────────────────────────
    public static final String WELCOME    = "WELCOME";
    public static final String START      = "START";
    public static final String ROUND      = "ROUND";
    public static final String STATE      = "STATE";
    public static final String INFO       = "INFO";
    public static final String ELIMINATED = "ELIMINATED";
    public static final String END        = "END";
    public static final String FULL       = "FULL";

    // ── End sub-tokens ────────────────────────────────────────────────────────
    public static final String WIN        = "WIN";
    public static final String LOSE       = "LOSE";

    // ── Client → Server tokens ────────────────────────────────────────────────
    public static final String GUESS      = "GUESS";

    // ── Game constants ────────────────────────────────────────────────────────
    public static final int    MAX_PLAYERS      = 4;
    public static final int    MIN_PLAYERS      = 2;
    public static final int    MAX_ATTEMPTS     = 6;
    public static final long   LOBBY_TIMEOUT_MS = 20_000L;
    public static final long   ROUND_TIMEOUT_MS = 30_000L;
    public static final String EMPTY_GUESS      = "";

    // ── ANSI color codes ──────────────────────────────────────────────────────
    public static final String RESET     = "\033[0m";
    public static final String BOLD      = "\033[1m";
    public static final String DIM       = "\033[2m";
    public static final String RED       = "\033[31m";
    public static final String GREEN     = "\033[32m";
    public static final String YELLOW    = "\033[33m";
    public static final String BLUE      = "\033[34m";
    public static final String MAGENTA   = "\033[35m";
    public static final String CYAN      = "\033[36m";
    public static final String WHITE     = "\033[37m";
    public static final String BR_RED    = "\033[91m";
    public static final String BR_GREEN  = "\033[92m";
    public static final String BR_YELLOW = "\033[93m";
    public static final String BR_CYAN   = "\033[96m";
    public static final String BR_WHITE  = "\033[97m";
    public static final String BG_RED    = "\033[41m";
    public static final String BG_GREEN  = "\033[42m";

    private Protocol() { /* utility */ }
}
