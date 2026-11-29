package com.avragramm.rap;

import java.util.Random;

/**
 * The prompter: random words and starter rhymes. Both phones get the same sequence from the session seed,
 * so nothing has to be sent for every new word (only a "next" press is shared).
 */
public final class RapWords {

    private RapWords() {
    }

    private static final String[] RU = {
            "город", "ночь", "деньги", "мечта", "кофе", "телефон", "ракета", "сердце", "дорога", "огонь",
            "зима", "лето", "космос", "школа", "улица", "друг", "время", "небо", "асфальт", "свобода",
            "звезда", "граница", "битва", "корона", "тень", "дождь", "мотор", "экран", "сила", "правда",
            "шахматы", "волна", "магнит", "ветер", "бетон", "кристалл", "пламя", "страх", "успех", "игра",
            "метро", "рассвет", "закат", "лабиринт", "компас", "ключ", "замок", "окно", "голос", "ритм",
            "бит", "микрофон", "сцена", "карта", "пульс", "тишина", "гроза", "шторм", "маяк", "робот",
            "пицца", "кроссовки", "вирус", "пароль", "сигнал", "чемпион", "трамвай", "гитара", "песок", "лёд",
    };
    private static final String[] RU_STARTERS = {
            "Я выхожу на бит — …", "Мой город не спит — …", "Слово за слово — …", "Время на часах — …",
            "Микрофон горит — …", "Ты слышишь этот ритм — …", "Каждый мой куплет — …", "Ночь, асфальт, неон — …",
            "Я пишу с нуля — …", "Этот бит как шторм — …", "Двигаюсь вперёд — …", "Рифмы как магнит — …",
    };
    private static final String[] EN = {
            "city", "night", "money", "dream", "coffee", "phone", "rocket", "heart", "road", "fire",
            "winter", "summer", "space", "school", "street", "friend", "time", "sky", "concrete", "freedom",
            "star", "border", "battle", "crown", "shadow", "rain", "engine", "screen", "power", "truth",
            "chess", "wave", "magnet", "wind", "crystal", "flame", "fear", "success", "game", "subway",
            "sunrise", "sunset", "maze", "compass", "key", "castle", "window", "voice", "rhythm", "beat",
            "microphone", "stage", "map", "pulse", "silence", "storm", "lighthouse", "robot", "pizza", "sneakers",
    };
    private static final String[] EN_STARTERS = {
            "I step on the beat — …", "My city never sleeps — …", "Word after word — …", "Clock on the wall — …",
            "The mic is on fire — …", "Hear the rhythm now — …", "Every verse I write — …", "Night, neon and rain — …",
    };

    public static boolean russian(String lang) {
        return lang == null || !lang.startsWith("en");
    }

    /** Prompt number {@code n} of a session: mostly a word, every fourth one a starter line. */
    public static String prompt(long seed, int n, String lang) {
        Random r = new Random(seed * 31 + n * 7919L);
        boolean ru = russian(lang);
        if (n % 4 == 3) {
            String[] s = ru ? RU_STARTERS : EN_STARTERS;
            return s[r.nextInt(s.length)];
        }
        String[] w = ru ? RU : EN;
        return w[r.nextInt(w.length)];
    }

    /** Seconds between automatic prompts. */
    public static final int EVERY_SEC = 12;
}
