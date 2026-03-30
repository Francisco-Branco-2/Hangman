package server;

import common.Protocol;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * HangmanServer is the main entry point for the server process.
 *
 * Lifecycle:
 *   1. Open ServerSocket on the configured port.
 *   2. Wait for the first player (blocking accept).
 *   3. Start 20-second lobby countdown; accept more players (up to 4).
 *   4. Launch GameSession on a dedicated thread.
 *   5. Continue accepting connections while the game runs, sending FULL to all.
 *
 * One game session per server run (no auto-restart, per spec).
 */
public class HangmanServer {

    private static final int DEFAULT_PORT = 12345;

    private final int port;
    private final AtomicInteger playerIdCounter = new AtomicInteger(1);

    public HangmanServer(int port) {
        this.port = port;
    }

    // ── Entry point ───────────────────────────────────────────────────────────

    public void start() {
        printBanner();
        System.out.printf("A escutar na porta %d...%n%n", port);

        try (ServerSocket serverSocket = new ServerSocket(port)) {

            List<PlayerHandler> lobby = new ArrayList<>();

            // ── Phase 1: wait for the first player (blocks until someone connects)
            System.out.println("[Lobby] À espera do primeiro jogador...");
            Socket firstSocket = serverSocket.accept();
            PlayerHandler first = buildHandler(firstSocket);
            lobby.add(first);
            first.sendWelcome(lobby.size());
            System.out.printf("[Lobby] Jogador %d conectou. Countdown de %ds iniciado.%n",
                    first.getPlayerId(), Protocol.LOBBY_TIMEOUT_MS / 1000);

            // ── Phase 2: lobby countdown — accept more players
            long deadline = System.currentTimeMillis() + Protocol.LOBBY_TIMEOUT_MS;
            serverSocket.setSoTimeout(500); // poll interval for deadline check

            while (lobby.size() < Protocol.MAX_PLAYERS) {
                long remaining = deadline - System.currentTimeMillis();

                if (remaining <= 0) {
                    if (lobby.size() >= Protocol.MIN_PLAYERS) {
                        System.out.printf("[Lobby] Timeout expirou com %d jogador(es). Iniciando jogo.%n",
                                lobby.size());
                        break;
                    }
                    // Not enough players — extend deadline and keep waiting
                    deadline = System.currentTimeMillis() + Protocol.LOBBY_TIMEOUT_MS;
                    System.out.printf("[Lobby] Apenas %d jogador(es). A aguardar mais %ds...%n",
                            lobby.size(), Protocol.LOBBY_TIMEOUT_MS / 1000);
                }

                try {
                    Socket s = serverSocket.accept();
                    PlayerHandler ph = buildHandler(s);
                    lobby.add(ph);
                    // Notify ALL lobby players of the updated headcount
                    for (PlayerHandler p : lobby) p.sendWelcome(lobby.size());
                    System.out.printf("[Lobby] Jogador %d conectou. Total: %d%n",
                            ph.getPlayerId(), lobby.size());

                    if (lobby.size() == Protocol.MAX_PLAYERS) {
                        System.out.println("[Lobby] Lobby cheio! A iniciar jogo.");
                        break;
                    }

                } catch (SocketTimeoutException e) {
                    // Normal polling tick — just check the deadline again
                }
            }

            // ── Phase 3: launch game session on its own thread
            GameSession session   = new GameSession(lobby);
            Thread      gameThread = new Thread(session, "GameSession");
            gameThread.start();

            // ── Phase 4: reject late arrivals while game is running
            serverSocket.setSoTimeout(1_000);
            System.out.println("[Servidor] Jogo em curso. Novas ligações serão rejeitadas.");

            while (gameThread.isAlive()) {
                try {
                    Socket late   = serverSocket.accept();
                    // Use a throwaway PlayerHandler just to send FULL
                    PlayerHandler reject = new PlayerHandler(0, late);
                    reject.sendFullAndClose();
                    System.out.println("[Servidor] Ligação tardia rejeitada (FULL).");
                } catch (SocketTimeoutException ignored) {
                    // Game still running — keep polling
                }
            }

            System.out.println("[Servidor] Sessão terminada. A encerrar.");

        } catch (IOException e) {
            System.err.println("[Servidor] Erro fatal: " + e.getMessage());
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private PlayerHandler buildHandler(Socket socket) throws IOException {
        return new PlayerHandler(playerIdCounter.getAndIncrement(), socket);
    }

    private void printBanner() {
        System.out.println("╔══════════════════════════════════════════════╗");
        System.out.println("║        HANGMAN — SERVIDOR MULTIJOGADOR       ║");
        System.out.println("║           Sistemas Distribuídos              ║");
        System.out.println("╚══════════════════════════════════════════════╝");
    }

    // ── main ──────────────────────────────────────────────────────────────────

    public static void main(String[] args) {
        int port = (args.length > 0) ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        new HangmanServer(port).start();
    }
}
