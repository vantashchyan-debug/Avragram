package com.avragramm.rap;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * The Rap Lab judge: scores a recognised verse (lines with word timings) on four criteria, 100 points in all.
 * <ul>
 *  <li>Rhymes, 40: line endings that rhyme (AABB / ABAB), stronger for long and double (multi-word) rhymes,
 *      weaker for verb rhymes, plus internal rhymes inside a line; the same word twice does not count.</li>
 *  <li>Meaning, 25: real sentences — function words in the lines, few repeats, normal line length; a bare
 *      list of rhyming words scores low here.</li>
 *  <li>Prompt words, 15: every prompter word woven into the verse.</li>
 *  <li>Rhythm, 20: word onsets close to the beat grid (8th notes) and a tempo that suits the BPM.</li>
 * </ul>
 * It works on text only, offline, the same way on both phones.
 */
public final class RapJudge {

    private RapJudge() {
    }

    public static final class Word {
        public String w;
        public float start, end;

        public Word(String w, float start, float end) {
            this.w = w;
            this.start = start;
            this.end = end;
        }
    }

    public static final class Line {
        public final ArrayList<Word> words = new ArrayList<>();

        public String text() {
            StringBuilder b = new StringBuilder();
            for (Word w : words) {
                if (b.length() > 0) b.append(' ');
                b.append(w.w);
            }
            return b.toString();
        }
    }

    public static final class Score {
        public int rhyme, meaning, bonus, rhythm;
        public String text = "";
        public final ArrayList<String> rhymes = new ArrayList<>();
        public final ArrayList<String> bonusWords = new ArrayList<>();
        public int words;

        public int total() {
            return rhyme + meaning + bonus + rhythm;
        }

        public JSONObject toJson() {
            try {
                JSONArray r = new JSONArray(), b = new JSONArray();
                for (String s : rhymes) r.put(s);
                for (String s : bonusWords) b.put(s);
                return new JSONObject().put("r", rhyme).put("m", meaning).put("b", bonus).put("t", rhythm)
                        .put("x", text).put("rp", r).put("bw", b).put("w", words);
            } catch (Exception e) {
                return new JSONObject();
            }
        }

        public static Score fromJson(JSONObject o) {
            Score s = new Score();
            s.rhyme = o.optInt("r");
            s.meaning = o.optInt("m");
            s.bonus = o.optInt("b");
            s.rhythm = o.optInt("t");
            s.text = o.optString("x");
            s.words = o.optInt("w");
            JSONArray r = o.optJSONArray("rp"), b = o.optJSONArray("bw");
            for (int i = 0; r != null && i < r.length(); i++) s.rhymes.add(r.optString(i));
            for (int i = 0; b != null && i < b.length(); i++) s.bonusWords.add(b.optString(i));
            return s;
        }
    }

    private static final String VOWELS = "аеёиоуыэюяaeiouy";
    private static final String[] VERB_ENDS = {"ться", "тся", "ать", "ять", "ить", "еть", "уть", "ешь", "ишь", "ала", "ила", "ела",
            "ал", "ил", "ел", "ет", "ит", "ут", "ют", "ат", "ят", "ем", "им", "ing", "ed"};
    private static final HashSet<String> FUNCTION = new HashSet<>(java.util.Arrays.asList(
            "я", "ты", "он", "она", "мы", "вы", "они", "и", "а", "но", "в", "на", "с", "по", "за", "из", "к", "у", "о", "об",
            "что", "как", "это", "не", "да", "мой", "моя", "твой", "все", "всё", "так", "же", "бы", "ли", "то", "для", "от",
            "до", "меня", "тебя", "мне", "тебе", "его", "её", "нас", "вас", "их", "где", "когда", "если", "там", "тут", "вот",
            "i", "you", "he", "she", "we", "they", "and", "but", "in", "on", "with", "for", "the", "a", "an", "to", "of",
            "my", "your", "is", "are", "am", "not", "it", "this", "that", "me", "at", "from", "when", "if", "like"));

    private static String norm(String w) {
        return w.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[^a-zа-я]", "");
    }

    private static boolean vowel(char c) {
        return VOWELS.indexOf(c) >= 0;
    }

    /** Ending from the n-th vowel counted from the end (1 = last vowel). */
    private static String tail(String w, int n) {
        int count = 0;
        for (int i = w.length() - 1; i >= 0; i--) {
            if (vowel(w.charAt(i)) && ++count == n) return w.substring(i);
        }
        return count > 0 && n > count ? w : "";
    }

    private static boolean verb(String w) {
        for (String e : VERB_ENDS) if (w.length() > e.length() + 1 && w.endsWith(e)) return true;
        return false;
    }

    private static int syllables(String w) {
        int n = 0;
        for (char c : w.toCharArray()) if (vowel(c)) n++;
        return Math.max(1, n);
    }

    /** Rhyme strength of two words, 0..5. */
    private static float rhymePair(String a, String b, String prevA, String prevB) {
        if (a.length() < 2 || b.length() < 2 || a.equals(b)) return 0;
        float s = 0;
        String a2 = tail(a, 2), b2 = tail(b, 2);
        String a1 = tail(a, 1), b1 = tail(b, 1);
        if (a2.length() >= 3 && a2.equals(b2)) s = 3;
        else if (a1.length() >= 2 && a1.equals(b1)) s = 2;
        else if (a.length() >= 3 && b.length() >= 3 && a.substring(a.length() - 2).equals(b.substring(b.length() - 2))) s = 1;
        else if (!a1.isEmpty() && !b1.isEmpty() && a1.charAt(0) == b1.charAt(0) && a.charAt(a.length() - 1) == b.charAt(b.length() - 1)) s = 0.7f; // assonance
        if (s == 0) return 0;
        if (verb(a) && verb(b)) s *= 0.6f; // verb rhymes are the cheapest
        if (prevA != null && prevB != null && !prevA.equals(prevB) && prevA.length() > 1 && prevB.length() > 1
                && tail(prevA, 1).equals(tail(prevB, 1)) && tail(prevA, 1).length() >= 2) {
            s += 2; // double rhyme over two words
        }
        return Math.min(5, s);
    }

    public static Score judge(List<Line> lines, List<String> prompts, int bpm, float seconds) {
        Score sc = new Score();
        ArrayList<Line> ls = new ArrayList<>();
        for (Line l : lines) if (!l.words.isEmpty()) ls.add(l);
        StringBuilder text = new StringBuilder();
        ArrayList<String> all = new ArrayList<>();
        for (Line l : ls) {
            if (text.length() > 0) text.append('\n');
            text.append(l.text());
            for (Word w : l.words) {
                String n = norm(w.w);
                if (!n.isEmpty()) all.add(n);
            }
        }
        sc.text = text.toString();
        sc.words = all.size();
        if (all.isEmpty()) return sc;

        // --- rhymes: line endings (neighbours and every second line) + internal
        float rh = 0;
        HashSet<String> used = new HashSet<>();
        for (int i = 0; i < ls.size(); i++) {
            for (int d = 1; d <= 2 && i + d < ls.size(); d++) {
                Line x = ls.get(i), y = ls.get(i + d);
                String a = norm(x.words.get(x.words.size() - 1).w), b = norm(y.words.get(y.words.size() - 1).w);
                String pa = x.words.size() > 1 ? norm(x.words.get(x.words.size() - 2).w) : null;
                String pb = y.words.size() > 1 ? norm(y.words.get(y.words.size() - 2).w) : null;
                float s = rhymePair(a, b, pa, pb);
                if (s > 0 && used.add(a + "|" + b)) {
                    rh += d == 1 ? s : s * 0.8f;
                    if (sc.rhymes.size() < 8) sc.rhymes.add(a + " — " + b + (s >= 4 ? " ×2" : ""));
                }
            }
            Line l = ls.get(i);
            for (int a = 0; a < l.words.size(); a++) {
                for (int b = a + 2; b < l.words.size(); b++) {
                    if (rhymePair(norm(l.words.get(a).w), norm(l.words.get(b).w), null, null) >= 3) rh += 0.8f;
                }
            }
        }
        // a long verse with few rhymes is not better than a short one with many: normalise by lines
        float perLine = rh / Math.max(1, ls.size() - 1);
        sc.rhyme = Math.round(Math.min(40, perLine * 14 + Math.min(10, rh)));

        // --- meaning
        int func = 0, linesWithFunc = 0;
        for (Line l : ls) {
            boolean has = false;
            for (Word w : l.words) if (FUNCTION.contains(norm(w.w))) {
                func++;
                has = true;
            }
            if (has) linesWithFunc++;
        }
        float funcLines = linesWithFunc / (float) ls.size();
        float funcShare = Math.min(1f, func / (all.size() * 0.25f));
        float unique = new HashSet<>(all).size() / (float) all.size();
        float avg = all.size() / (float) ls.size();
        float lenScore = avg < 3 ? avg / 3f : avg > 14 ? Math.max(0.3f, 1 - (avg - 14) / 14f) : 1f;
        float meaning = 0.35f * funcLines + 0.25f * funcShare + 0.2f * Math.min(1f, unique / 0.75f) + 0.2f * lenScore;
        if (all.size() < 8) meaning *= all.size() / 8f;
        sc.meaning = Math.round(25 * meaning);

        // --- prompt words
        int bonus = 0;
        for (String p : prompts) {
            String pn = norm(p.split(" ")[0]);
            if (pn.length() < 3) continue;
            String stem = pn.substring(0, Math.min(pn.length(), Math.max(3, pn.length() - 2)));
            for (String w : all) {
                if (w.startsWith(stem)) {
                    bonus += 5;
                    sc.bonusWords.add(p);
                    break;
                }
            }
        }
        sc.bonus = Math.min(15, bonus);

        // --- rhythm
        float eighth = 60f / bpm / 2f;
        int onGrid = 0, timed = 0, syl = 0;
        for (Line l : ls) for (Word w : l.words) {
            syl += syllables(norm(w.w));
            if (w.end > w.start) {
                timed++;
                float ph = (w.start % eighth) / eighth;
                float dist = Math.min(ph, 1 - ph);
                if (dist < 0.25f) onGrid++;
            }
        }
        float onBeat = timed == 0 ? 0.5f : onGrid / (float) timed;
        float sps = syl / Math.max(5f, seconds);
        float lo = bpm / 60f * 1.2f, hi = bpm / 60f * 4.5f;
        float tempo = sps < lo ? sps / lo : sps > hi ? Math.max(0, 1 - (sps - hi) / hi) : 1f;
        sc.rhythm = Math.round(20 * (0.55f * onBeat + 0.45f * tempo));
        return sc;
    }
}
