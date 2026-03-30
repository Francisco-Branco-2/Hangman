# Hangman Multiplayer — Sistemas Distribuídos

Implementação de um Jogo da Forca multijogador síncrono em Java, utilizando arquitetura cliente-servidor com TCP/IP, threads e mecanismos de sincronização.

---

## Estrutura do Projeto

```
hangman/
├── src/
│   ├── common/
│   │   ├── Protocol.java       # Constantes do protocolo de comunicação
│   │   └── WordBank.java       # Lista de 100 palavras + seleção aleatória
│   ├── server/
│   │   ├── HangmanServer.java  # Ponto de entrada do servidor
│   │   ├── GameSession.java    # Coordena o ciclo de rondas e sincronização
│   │   ├── GameState.java      # Estado partilhado do jogo (thread-safe)
│   │   └── PlayerHandler.java  # Gestão de um cliente conectado
│   └── client/
│       └── HangmanClient.java  # Cliente interativo (consola)
├── Makefile
└── README.md
```

---

## Compilação

### Com Make
```bash
make compile
```

### Manualmente
```bash
mkdir -p bin
javac -sourcepath src -d bin \
    src/common/Protocol.java \
    src/common/WordBank.java \
    src/server/GameState.java \
    src/server/PlayerHandler.java \
    src/server/GameSession.java \
    src/server/HangmanServer.java \
    src/client/HangmanClient.java
```

---

## Execução

### 1. Iniciar o Servidor

```bash
# Com Make (porta 12345 por defeito)
make server

# Ou manualmente
java -cp bin server.HangmanServer [PORT]

# Exemplo com porta personalizada
java -cp bin server.HangmanServer 9999
```

### 2. Iniciar Clientes (em terminais separados)

```bash
# Com Make (localhost:12345 por defeito)
make client

# Ou manualmente
java -cp bin client.HangmanClient [HOST] [PORT]

# Exemplo com servidor remoto
java -cp bin client.HangmanClient 192.168.1.100 9999
```

Para testar com 2–4 jogadores, abra múltiplos terminais e execute o cliente em cada um.

---

## Protocolo de Comunicação

### Servidor → Cliente

| Mensagem | Descrição |
|---|---|
| `WELCOME <id> <total>` | ID do jogador e total de jogadores no lobby |
| `START <mask> <attempts> <timeout_ms>` | Início do jogo com estado inicial |
| `ROUND <k> <mask> <attempts> <used>` | Início de uma ronda |
| `STATE <mask> <attempts> <used>` | Estado atualizado após processamento das jogadas |
| `END WIN <winner_ids> <word>` | Vitória: IDs dos vencedores e palavra correta |
| `END LOSE <word>` | Derrota: palavra correta |
| `FULL` | Servidor cheio — ligação encerrada |

### Cliente → Servidor

| Mensagem | Exemplo |
|---|---|
| `GUESS <texto>` | `GUESS a` ou `GUESS computador` |

---

## Decisões de Implementação

### Arquitetura de Threads

- **Modelo one-thread-per-client**: cada `PlayerHandler` gere a comunicação com um cliente.
- **`GameSession` corre numa thread dedicada** separada da thread de aceitação de ligações.
- **Recolha de guesses em paralelo**: dentro de cada ronda, o `GameSession` usa um `ExecutorService` com `newFixedThreadPool` para chamar `waitForRoundGuess()` em todos os jogadores concorrentemente. Assim, todos têm o mesmo tempo de ronda independentemente do número de jogadores.

### Sincronização e Secções Críticas

- **`GameState`**: todos os métodos que leem ou escrevem estado partilhado (máscara, tentativas, letras usadas) são `synchronized`. Isto garante consistência sem condições de corrida mesmo que múltiplas threads acedam ao objeto.
- **`HangmanClient.waitForGuess()`**: usa `wait()`/`notifyAll()` sobre o monitor do próprio objeto para comunicação eficiente entre a thread de leitura stdin e a thread principal.
- **`PlayerHandler.currentGuess`**: declarado `volatile` pois é escrito pela thread do handler e lido pela thread do `GameSession` após a barreira implícita do `Future.get()`.

### Timeout por Ronda

- O servidor configura `socket.setSoTimeout()` em cada `PlayerHandler` antes de iniciar a espera de input. Um `SocketTimeoutException` é capturado silenciosamente e o guess fica como string vazia, consumindo uma tentativa se todos os jogadores falharem.

### Regras de Tentativas

- Uma tentativa é consumida quando: (a) a letra não existe na palavra; (b) a palavra completa está errada; (c) todos os jogadores não responderam a tempo.
- Letras duplicadas são idempotentes (não penalizam).
- O número de tentativas é global e partilhado por todos os jogadores.

### Condições de Fim

- **Vitória**: um ou mais jogadores acertam a palavra completa na mesma ronda, ou a máscara fica completamente revelada por letras.
- **Derrota**: tentativas chegam a zero.
- Após o fim, o servidor envia a mensagem `END` e fecha todas as ligações.

---

## Requisitos

- Java 8 ou superior
- `make` (opcional, para usar o Makefile)
