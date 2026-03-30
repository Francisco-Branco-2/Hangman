package common;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * WordBank provides a fixed list of 100 words used in the Hangman game.
 * Words are randomly selected at the start of each game session.
 */
public final class WordBank {

    private static final List<String> WORDS = Collections.unmodifiableList(Arrays.asList(
            // Technology
            "computador", "teclado", "monitor", "servidor", "protocolo",
            "algoritmo", "software", "hardware", "internet", "programa",
            // Science
            "quimica", "biologia", "molecula", "gravidade", "energia",
            "electrons", "neutrons", "protons", "galaxia", "universo",
            // Nature
            "montanha", "floresta", "oceano", "vulcao", "deserto",
            "peninsula", "tempestade", "horizonte", "planicie", "cascata",
            // Animals
            "elefante", "leopardo", "tartaruga", "flamingo", "pinguim",
            "crocodilo", "camaleao", "papagaio", "borboleta", "escorpiao",
            // Food
            "chocolate", "abacaxi", "morango", "beterraba", "espinafre",
            "cogumelo", "cenoura", "pimento", "alecrim", "canela",
            // Places
            "portugal", "amazonia", "himalaia", "antartida", "sahara",
            "patagonia", "california", "maldivas", "mongolia", "laponia",
            // Objects
            "bicicleta", "helicoptero", "submarino", "telescopio", "microscopio",
            "calculadora", "frigorifico", "aspirador", "impressora", "relogio",
            // Abstract
            "liberdade", "justica", "sabedoria", "criatividade", "persistencia",
            "imaginacao", "curiosidade", "solidariedade", "felicidade", "coragem",
            // Sports
            "basquetebol", "voleibol", "natacao", "ciclismo", "ginastica",
            "atletismo", "esgrima", "hipismo", "badminton", "karate",
            // Arts
            "pintura", "escultura", "literatura", "fotografia", "arquitectura",
            "cinematografia", "coreografia", "dramaturgia", "ceramica", "gravura",
            // Body
            "cerebro", "esqueleto", "musculo", "vertebra", "esofago",
            "pancreas", "cerebelo", "ligamento", "cartilagem", "arterias",
            // Misc
            "aventura", "misterio", "labirinto", "tesouro", "aventureiro",
            "explorador", "navegador", "descoberta", "horizonte", "travessia",
            // Science extended
            "fotossintese", "metamorfose", "ecosistema", "biodiversidade", "magnetismo",
            "termodinamica", "relatividade", "mecânica", "geometria", "algebra",
            // Random
            "capacidade", "qualidade", "velocidade", "quantidade", "facilidade",
            "dificuldade", "tranquilidade", "possibilidade", "realidade", "eternidade"
    ));

    private static final Random RANDOM = new Random();

    private WordBank() {
        // Utility class — not instantiable
    }

    /**
     * Returns a randomly chosen word from the word bank.
     *
     * @return a lowercase word string
     */
    public static String pickRandom() {
        return WORDS.get(RANDOM.nextInt(WORDS.size()));
    }

    /**
     * Returns the total number of words available.
     */
    public static int size() {
        return WORDS.size();
    }
}
