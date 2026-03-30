package client;

import common.Protocol;

import java.io.*;
import java.net.Socket;
import java.util.Scanner;

import static common.Protocol.*;

/**
 * HangmanClient — interactive console client for the multiplayer Hangman game.
 *
 * States this client can be in:
 *   LOBBY      — waiting for the game to start (after WELCOME, before START)
 *   PLAYING    — actively submitting guesses each round
 *   SPECTATING — eliminated by wrong word guess; watching but not playing
 *   FINISHED   — game ended (WIN or LOSE)
 *
 * ELIMINATED message:
 *   When received with our own ID → switch to spectator mode.
 *   When received with another ID → display notification and keep playing.
 *
 * In spectator mode:
 *   - ROUND messages still render the board (so we watch the game evolve).
 *   - Instead of prompting for input, a "spectator" notice is shown.
 *   - No GUESS is sent to the server (the server also ignores eliminated players).
 */
public class HangmanClient {

    private static final String DEFAULT_HOST = "localhost";
    private static final int    DEFAULT_PORT = 12345;

    private final String host;
    private final int    port;

    // Shared between main thread and InputReader thread
    private String  pendingGuess  = null;   // guarded by this object's monitor

    // Client state
    private int     myId          = 0;
    private boolean eliminated    = false;  // true → spectator mode

    public HangmanClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    // ── Connection ────────────────────────────────────────────────────────────

    public void connect() {
        printSplash();
        System.out.printf(CYAN + "  Conectando a %s:%d..." + RESET + "%n%n", host, port);

        try (Socket socket = new Socket(host, port);
             BufferedReader in  = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter    out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream()), true)) {

            System.out.println(BR_GREEN + "  ✔  Conectado ao servidor!" + RESET);

            Thread inputThread = buildInputThread();
            inputThread.setDaemon(true);
            inputThread.start();

            String line;
            while ((line = in.readLine()) != null) {
                handleServerMessage(line, out);
            }

            System.out.println(DIM + "\n  [Ligação encerrada pelo servidor]" + RESET);

        } catch (IOException e) {
            System.err.println(BR_RED + "  [Erro] " + e.getMessage() + RESET);
        }
    }

    // ── Message dispatch ──────────────────────────────────────────────────────

    private void handleServerMessage(String raw, PrintWriter out) {
        if (raw == null || raw.isEmpty()) return;

        // No-limit split: every space-separated token has its own index
        String[] t = raw.split(" ");

        switch (t[0]) {
            case WELCOME:    handleWelcome(t);         break;
            case START:      handleStart(t);           break;
            case ROUND:      handleRound(t, out);      break;
            case STATE:      handleState(t);           break;
            case INFO:       handleInfo(raw);          break;
            case ELIMINATED: handleEliminated(t);      break;
            case END:        handleEnd(t);             break;
            case FULL:       handleFull();             break;
            default:         /* ignore unknown */      break;
        }
    }

    // ── Handlers ─────────────────────────────────────────────────────────────

    /** WELCOME <id> <total> */
    private void handleWelcome(String[] t) {
        String id    = get(t, 1, "?");
        String total = get(t, 2, "?");
        try { myId = Integer.parseInt(id); } catch (NumberFormatException ignored) {}

        System.out.println(BR_YELLOW + "  ╔══════════════════════════════════════════╗" + RESET);
        System.out.printf (BR_YELLOW + "  ║ " + RESET + BOLD + " Você é o Jogador #%-2s" + RESET
                         + DIM + "  (no lobby: %s/%d)          " + RESET
                         + BR_YELLOW + "║%n" + RESET, id, total, MAX_PLAYERS);
        System.out.println(BR_YELLOW + "  ╚══════════════════════════════════════════╝" + RESET);
        System.out.println(DIM + "  ⏳  À espera que o jogo comece..." + RESET);
    }

    /** START <mask> <attempts> <roundTimeoutMs> */
    private void handleStart(String[] t) {
        String mask    = get(t, 1, "?");
        String att     = get(t, 2, "?");
        long   timeout = parseLong(get(t, 3, "30000"));

        System.out.println();
        System.out.println(BG_GREEN + BOLD + "  ==========================================  " + RESET);
        System.out.println(BG_GREEN + BOLD + "          🎮   JOGO INICIADO!               " + RESET);
        System.out.println(BG_GREEN + BOLD + "  ==========================================  " + RESET);
        System.out.println();
        System.out.printf(CYAN + "  Palavra  : " + RESET + BOLD + "%s" + RESET
                        + DIM + "  (%d letras)%n" + RESET, formatMask(mask), mask.length());
        System.out.printf(CYAN + "  Tentativas disponíveis : " + RESET + BOLD + GREEN + "%s%n" + RESET, att);
        System.out.printf(CYAN + "  Tempo por ronda        : " + RESET + BOLD + "%ds%n%n" + RESET, timeout / 1000);
        printRules();
    }

    /** ROUND <k> <mask> <attempts> <usedLetters> */
    private void handleRound(String[] t, PrintWriter out) {
        String round = get(t, 1, "?");
        String mask  = get(t, 2, "?");
        String att   = get(t, 3, "?");
        String used  = get(t, 4, "-");

        printBoard(round, mask, att, used);

        if (eliminated) {
            // ── Spectator mode: show notice, do NOT read input, do NOT send GUESS
            System.out.println(MAGENTA + "  👁  Estás a assistir como espectador — aguarda o fim do jogo." + RESET);
            // Do not send any GUESS; the server ignores eliminated players anyway.
            return;
        }

        // ── Active player: prompt for guess ───────────────────────────────
        System.out.print(BR_CYAN + "\n  ✏  A tua jogada (letra ou palavra): " + RESET);
        System.out.flush();

        String guess = waitForGuess(ROUND_TIMEOUT_MS - 1_000L);

        if (guess == null || guess.isEmpty()) {
            System.out.println(BR_RED + "\n  ⏰  Tempo esgotado! Nenhuma jogada enviada." + RESET);
            guess = "";
        } else {
            System.out.println();
        }

        out.println(GUESS + " " + guess);
        System.out.printf(DIM + "  [→ Servidor] GUESS %s%n" + RESET, guess);
    }

    /** STATE <mask> <attempts> <usedLetters> */
    private void handleState(String[] t) {
        String mask = get(t, 1, "?");
        String att  = get(t, 2, "?");
        String used = get(t, 3, "-");

        int attInt = parseInt(att);
        int wrong  = MAX_ATTEMPTS - attInt;

        System.out.println();
        System.out.println(CYAN + "  ┌─── Resultado da ronda ────────────────────┐" + RESET);
        System.out.println(CYAN + "  │" + RESET + "  Palavra:    " + BOLD + formatMask(mask) + RESET);
        System.out.print  (CYAN + "  │" + RESET + "  Tentativas: ");
        System.out.println(attemptsBar(attInt) + DIM + "  " + attInt + "/" + MAX_ATTEMPTS + RESET);
        System.out.println(CYAN + "  │" + RESET + "  " + dangerLabel(wrong));
        System.out.println(CYAN + "  │" + RESET + "  Letras: " + YELLOW + formatUsedLetters(used) + RESET);
        System.out.println(CYAN + "  └───────────────────────────────────────────┘" + RESET);
        System.out.println();
    }

    /** INFO <text...> — coloured by sentiment */
    private void handleInfo(String raw) {
        String text = raw.length() > INFO.length() + 1
                ? raw.substring(INFO.length() + 1)
                : raw;

        String color;
        if (text.contains("LETRA CERTA") || text.contains("CORRETO")) {
            color = BR_GREEN;
        } else if (text.contains("não existe") || text.contains("errada") || text.contains("ELIMINADO")) {
            color = BR_RED;
        } else if (text.contains("tempo") || text.contains("respondeu") || text.contains("⚠")) {
            color = YELLOW;
        } else {
            color = CYAN;
        }

        System.out.println(color + "  ℹ  " + text + RESET);
    }

    /**
     * ELIMINATED <eliminatedId> <wrongWord>
     *
     * Received by ALL clients whenever any player is eliminated.
     * If the eliminated ID is ours → switch to spectator mode and show
     * the elimination screen. Otherwise show a notice and keep playing.
     */
    private void handleEliminated(String[] t) {
        int    elimId   = parseInt(get(t, 1, "0"));
        String wrongWord = get(t, 2, "?");

        if (elimId == myId) {
            // ── We were eliminated ─────────────────────────────────────────
            eliminated = true;
            printSelfEliminated(wrongWord);
        } else {
            // ── Someone else was eliminated ───────────────────────────────
            System.out.println();
            System.out.println(BR_RED + "  ╔══════════════════════════════════════════╗" + RESET);
            System.out.printf (BR_RED + "  ║ " + RESET + BOLD + RED
                             + "  💀  Jogador %d foi eliminado!              " + RESET
                             + BR_RED + "║%n" + RESET, elimId);
            System.out.printf (BR_RED + "  ║ " + RESET
                             + DIM + "  Tentou adivinhar: %-22s" + RESET
                             + BR_RED + "║%n" + RESET, wrongWord);
            System.out.println(BR_RED + "  ╚══════════════════════════════════════════╝" + RESET);
            System.out.println();
        }
    }

    /** END WIN <ids> <word>  or  END LOSE <word> */
    private void handleEnd(String[] t) {
        String sub  = get(t, 1, "");
        System.out.println();

        if (WIN.equals(sub)) {
            String ids  = get(t, 2, "?");
            String word = get(t, 3, "?");
            boolean iWon = ids.contains(String.valueOf(myId));
            printEndWin(iWon, ids, word);
        } else {
            String word = get(t, 2, "?");
            printEndLose(word);
        }
    }

    private void handleFull() {
        System.out.println();
        System.out.println(BR_RED + "  ╔══════════════════════════════════════════╗" + RESET);
        System.out.println(BR_RED + "  ║  ⚠   SERVIDOR CHEIO — Tente mais tarde  ║" + RESET);
        System.out.println(BR_RED + "  ╚══════════════════════════════════════════╝" + RESET);
    }

    // ── Input thread ──────────────────────────────────────────────────────────

    private Thread buildInputThread() {
        return new Thread(() -> {
            Scanner sc = new Scanner(System.in);
            while (sc.hasNextLine()) {
                String line = sc.nextLine().trim();
                synchronized (HangmanClient.this) {
                    pendingGuess = line;
                    HangmanClient.this.notifyAll();
                }
            }
        }, "InputReader");
    }

    private synchronized String waitForGuess(long timeoutMs) {
        pendingGuess = null;
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (pendingGuess == null) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) break;
            try { wait(remaining); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        String result = pendingGuess;
        pendingGuess  = null;
        return result;
    }

    // ── Rendering ─────────────────────────────────────────────────────────────

    private void printSplash() {
        System.out.println();
        System.out.println(BOLD + BR_YELLOW
                + "  ██╗  ██╗ █████╗ ███╗   ██╗ ██████╗ ███╗   ███╗ █████╗ ███╗  ██╗" + RESET);
        System.out.println(BOLD + BR_YELLOW
                + "  ██║  ██║██╔══██╗████╗  ██║██╔════╝ ████╗ ████║██╔══██╗████╗ ██║" + RESET);
        System.out.println(BOLD + WHITE
                + "  ███████║███████║██╔██╗ ██║██║  ███╗██╔████╔██║███████║██╔██╗██║" + RESET);
        System.out.println(BOLD + WHITE
                + "  ██╔══██║██╔══██║██║╚██╗██║██║   ██║██║╚██╔╝██║██╔══██║██║╚████║" + RESET);
        System.out.println(BOLD + CYAN
                + "  ██║  ██║██║  ██║██║ ╚████║╚██████╔╝██║ ╚═╝ ██║██║  ██║██║ ╚███║" + RESET);
        System.out.println(BOLD + CYAN
                + "  ╚═╝  ╚═╝╚═╝  ╚═╝╚═╝  ╚═══╝ ╚═════╝ ╚═╝     ╚═╝╚═╝  ╚═╝╚═╝  ╚══╝" + RESET);
        System.out.println();
        System.out.println(DIM + "              ☠  Multiplayer Edition  ☠" + RESET);
        System.out.println();
    }

    private void printRules() {
        System.out.println(DIM + "  ─────────────────────────────────────────────" + RESET);
        System.out.println(DIM + "  Regras:" + RESET);
        System.out.println(DIM + "  • Propõe uma letra → ex: a" + RESET);
        System.out.println(DIM + "  • Tenta a palavra completa → ex: computador" + RESET);
        System.out.println(BR_RED + BOLD + "  • ⚠  Palavra errada = eliminado na hora!" + RESET);
        System.out.println(DIM + "  • Letra errada = -1 tentativa (partilhada)" + RESET);
        System.out.println(DIM + "  ─────────────────────────────────────────────" + RESET);
        System.out.println();
    }

    /** Full game board for a round. */
    private void printBoard(String round, String mask, String att, String used) {
        int attInt = parseInt(att);
        int wrong  = MAX_ATTEMPTS - attInt;

        System.out.println();
        System.out.println(BOLD + BR_YELLOW
                + "  ╔══════════════════════════════════════════╗" + RESET);
        System.out.printf(BOLD + BR_YELLOW + "  ║ " + RESET
                + " ☠  RONDA " + BOLD + "%-3s" + RESET
                + DIM + "  Tempo: %ds" + RESET
                + (eliminated ? MAGENTA + BOLD + "  [ESPECTADOR]  " + RESET : "              ")
                + BR_YELLOW + "║%n" + RESET,
                round, ROUND_TIMEOUT_MS / 1000);
        System.out.println(BR_YELLOW
                + "  ╠══════════════════════════════════════════╣" + RESET);

        // Hangman art
        for (String line : hangmanArt(wrong)) {
            System.out.println(BR_YELLOW + "  ║ " + RESET + line);
        }

        System.out.println(BR_YELLOW
                + "  ╠══════════════════════════════════════════╣" + RESET);

        // Word mask
        System.out.println(BR_YELLOW + "  ║ " + RESET + BOLD + " Palavra:" + RESET);
        System.out.println(BR_YELLOW + "  ║ " + RESET + "   " + formatMask(mask));
        System.out.println(BR_YELLOW + "  ║ " + RESET);

        // Attempts bar + danger
        System.out.println(BR_YELLOW + "  ║ " + RESET
                + " Tentativas: " + attemptsBar(attInt)
                + DIM + "  " + attInt + "/" + MAX_ATTEMPTS + RESET);
        System.out.println(BR_YELLOW + "  ║ " + RESET + " " + dangerLabel(wrong));
        System.out.println(BR_YELLOW + "  ║ " + RESET);

        // Used letters
        System.out.println(BR_YELLOW + "  ║ " + RESET
                + " Letras usadas: " + YELLOW + formatUsedLetters(used) + RESET);

        System.out.println(BR_YELLOW
                + "  ╚══════════════════════════════════════════╝" + RESET);
    }

    /** ASCII hangman art: body parts appear progressively (0–6 wrong). */
    private String[] hangmanArt(int wrong) {
        String head = wrong >= 1 ? RED + BOLD + "O" + RESET : " ";
        String body = wrong >= 2 ? RED + "|" + RESET        : " ";
        String lArm = wrong >= 3 ? RED + "/" + RESET        : " ";
        String rArm = wrong >= 4 ? RED + "\\" + RESET       : " ";
        String lLeg = wrong >= 5 ? RED + "/" + RESET        : " ";
        String rLeg = wrong >= 6 ? RED + "\\" + RESET       : " ";

        return new String[]{
            WHITE + "   +---+" + RESET,
            WHITE + "   |   |" + RESET,
            "   " + head + "   " + WHITE + "|" + RESET,
            "  " + lArm + body + rArm + "  " + WHITE + "|" + RESET,
            "  " + lLeg + " " + rLeg + "  " + WHITE + "|" + RESET,
            WHITE + "       |" + RESET,
            WHITE + "   ======" + RESET
        };
    }

    /** Screen shown to the player who was just eliminated. */
    private void printSelfEliminated(String wrongWord) {
        System.out.println();
        System.out.println(BG_RED + BOLD
                + "  ╔══════════════════════════════════════════╗  " + RESET);
        System.out.println(BG_RED + BOLD
                + "  ║     💀  FOSTE ELIMINADO!  💀             ║  " + RESET);
        System.out.println(BG_RED + BOLD
                + "  ╠══════════════════════════════════════════╣  " + RESET);
        System.out.printf (BG_RED
                + "  ║  Tentaste adivinhar: %-20s║  %n" + RESET, wrongWord);
        System.out.println(BG_RED
                + "  ║  Essa palavra estava errada...           ║  " + RESET);
        System.out.println(BG_RED + BOLD
                + "  ╠══════════════════════════════════════════╣  " + RESET);
        System.out.println(BG_RED
                + "  ║  Podes continuar a assistir ao jogo.     ║  " + RESET);
        System.out.println(BG_RED
                + "  ║  Os outros jogadores continuam a jogar!  ║  " + RESET);
        System.out.println(BG_RED + BOLD
                + "  ╚══════════════════════════════════════════╝  " + RESET);
        System.out.println();
        System.out.println(MAGENTA + "  👁  Modo espectador ativado." + RESET);
        System.out.println();
    }

    private void printEndWin(boolean iWon, String ids, String word) {
        if (iWon) {
            System.out.println(BG_GREEN + BOLD
                    + "  ╔══════════════════════════════════════════╗" + RESET);
            System.out.println(BG_GREEN + BOLD
                    + "  ║   🎉  PARABÉNS! GANHASTE!  🎉           ║" + RESET);
            System.out.println(BG_GREEN + BOLD
                    + "  ╠══════════════════════════════════════════╣" + RESET);
            System.out.printf (BG_GREEN
                    + "  ║  Vencedores: Jogadores %-18s║%n" + RESET, ids);
            System.out.printf (BG_GREEN + BOLD
                    + "  ║  A palavra era: %-24s║%n" + RESET, word.toUpperCase());
            System.out.println(BG_GREEN + BOLD
                    + "  ╚══════════════════════════════════════════╝" + RESET);
        } else {
            // Eliminated spectator watching others win
            System.out.println(BR_YELLOW + BOLD
                    + "  ╔══════════════════════════════════════════╗" + RESET);
            System.out.println(BR_YELLOW + BOLD
                    + "  ║   🏅  JOGO TERMINADO — VITÓRIA!          ║" + RESET);
            System.out.println(BR_YELLOW
                    + "  ╠══════════════════════════════════════════╣" + RESET);
            System.out.printf (BR_YELLOW
                    + "  ║  Vencedores: Jogadores %-18s║%n" + RESET, ids);
            System.out.printf (BR_YELLOW
                    + "  ║  A palavra era: %-24s║%n" + RESET, word.toUpperCase());
            System.out.println(BR_YELLOW
                    + "  ╚══════════════════════════════════════════╝" + RESET);
        }
        System.out.println();
    }

    private void printEndLose(String word) {
        System.out.println(BR_RED + BOLD
                + "  ╔══════════════════════════════════════════╗" + RESET);
        System.out.println(BR_RED + BOLD
                + "  ║   💀  FIM DO JOGO — DERROTA TOTAL!       ║" + RESET);
        System.out.println(BR_RED
                + "  ╠══════════════════════════════════════════╣" + RESET);
        System.out.printf (BR_RED
                + "  ║  A palavra era: %-24s║%n" + RESET, word.toUpperCase());
        System.out.println(BR_RED + BOLD
                + "  ╚══════════════════════════════════════════╝" + RESET);
        System.out.println();
    }

    // ── Formatting helpers ────────────────────────────────────────────────────

    /** "computador" → "C _ M P U T _ D _ R" with colour per character. */
    private String formatMask(String mask) {
        if (mask == null || mask.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (char c : mask.toCharArray()) {
            if (c == '_') sb.append(DIM).append('_').append(RESET).append(' ');
            else          sb.append(BOLD).append(BR_GREEN).append(Character.toUpperCase(c)).append(RESET).append(' ');
        }
        return sb.toString().trim();
    }

    /** "a,e,r" → "A E R" */
    private String formatUsedLetters(String used) {
        if (used == null || used.isEmpty() || "-".equals(used)) return "-";
        return used.toUpperCase().replace(",", " ");
    }

    /** Coloured block progress bar: ████░░ */
    private String attemptsBar(int remaining) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            if (i < remaining) {
                sb.append(remaining > 3 ? GREEN : remaining > 1 ? YELLOW : BR_RED);
                sb.append("█").append(RESET);
            } else {
                sb.append(DIM).append("░").append(RESET);
            }
        }
        return sb.toString();
    }

    private String dangerLabel(int wrong) {
        if (wrong == 0)      return BR_GREEN  + "✔  Em segurança"      + RESET;
        else if (wrong <= 2) return BR_YELLOW + "⚠  Cuidado!"          + RESET;
        else if (wrong <= 4) return YELLOW    + "⚠  Perigo!"           + RESET;
        else if (wrong == 5) return BR_RED    + "☠  Situação crítica!" + RESET;
        else                 return BR_RED    + BOLD + "☠  ENFORCADO!" + RESET;
    }

    // ── Safe parsers & array access ───────────────────────────────────────────

    private int    parseInt(String s)  { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 0; } }
    private long   parseLong(String s) { try { return Long.parseLong(s);   } catch (NumberFormatException e) { return 30_000L; } }
    private String get(String[] a, int i, String def) { return (a != null && i < a.length) ? a[i] : def; }

    // ── main ──────────────────────────────────────────────────────────────────

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : DEFAULT_HOST;
        int    port = DEFAULT_PORT;
        if (args.length > 1) {
            try { port = Integer.parseInt(args[1]); } catch (NumberFormatException ignored) {}
        }
        new HangmanClient(host, port).connect();
    }
}
