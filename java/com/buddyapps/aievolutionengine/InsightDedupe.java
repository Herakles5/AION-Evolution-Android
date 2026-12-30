package com.buddyapps.aievolutionengine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Semantic deduplication ("Wiederholungsfilter") for insights, rules and crystallized
 * knowledge. Pure Java 8, no Android dependencies.
 */
public final class InsightDedupe {
    private static final Pattern LEADING_MARKER = Pattern.compile("^\\s*\\[[^\\]]*\\]\\s*");
    private static final Pattern GEN_PREFIX = Pattern.compile("^Gen\\s+\\d+\\s*:", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEADING_NUMBERING = Pattern.compile("^\\s*\\d+[.)]\\s*");
    private static final Pattern WORD = Pattern.compile("[a-zäöüß]+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private static final double JACCARD_THRESHOLD = 0.45;
    private static final double CONTAINMENT_THRESHOLD = 0.68;
    private static final int CONTAINMENT_MIN_INTERSECTION = 4;
    private static final double NGRAM_COSINE_THRESHOLD = 0.64;

    private static final Set<String> STOPWORDS = new HashSet<>();

    static {
        String[] words = {
            // English common / function words
            "a", "an", "the", "and", "or", "but", "if", "of", "to", "in", "on", "for", "with", "within",
            "as", "is", "are", "be", "been", "being", "by", "that", "this", "these", "those", "it", "its",
            "itself", "from", "at", "into", "their", "theirs", "them", "they", "your", "yours", "you",
            "yourself", "we", "our", "ours", "ourselves", "he", "him", "his", "she", "her", "hers",
            "i", "me", "my", "mine", "us", "not", "no", "nor", "ensure", "ensures", "ensured", "ensuring",
            "while", "whilst", "without", "through", "than", "then", "so", "such", "can", "cannot",
            "could", "should", "shall", "will", "would", "may", "might", "must", "each", "every", "all",
            "any", "more", "most", "other", "others", "some", "only", "own", "same", "too", "very",
            "just", "also", "which", "when", "what", "who", "whom", "where", "why", "how", "there",
            "here", "have", "has", "had", "having", "do", "does", "did", "doing", "up", "out", "about",
            "over", "under", "between", "among", "against", "during", "before", "after", "above",
            "below", "off", "down", "further", "once", "both", "few", "many", "much",
            // Template / boilerplate words
            "aion", "nexus", "system", "systems", "cognitive", "module", "modules", "here",
            "numbered", "outline", "section", "sections", "answer", "start", "following", "insight",
            "insights", "knowledge", "crystallized", "wisdom", "task", "tasks", "known",
            "rule", "rules", "goal", "goals", "step", "steps", "approach", "process",
            "new", "next", "concrete", "future", "current", "important", "key", "based",
            "given", "using", "use", "used", "uses", "make", "makes", "making",
            "provide", "provides", "provided", "keep", "keeps", "keeping",
            // German common / function words
            "und", "oder", "aber", "wenn", "dann", "als", "mit", "von", "zu", "zum", "zur", "im", "am",
            "an", "auf", "für", "aus", "bei", "beim", "nach", "über", "unter", "durch", "gegen", "ohne",
            "zwischen", "vor", "hinter", "neben", "ist", "sind", "war", "waren", "wird", "werden",
            "wurde", "wurden", "sein", "seine", "seinen", "seinem", "seiner", "seines", "nicht",
            "kein", "keine", "keinen", "keiner", "sich", "ich", "du", "er", "sie", "es", "wir", "ihr",
            "man", "auch", "noch", "nur", "sehr", "kann", "können", "muss", "müssen", "soll",
            "sollten", "haben", "hat", "hatte", "hatten", "habe", "diese", "dieser", "dieses",
            "diesen", "diesem", "welche", "welcher", "welches", "was", "wer", "wo", "wann", "warum",
            "wie", "wieder", "jetzt", "heute", "morgen", "dort", "selbst", "solche", "solcher",
            "solches", "alle", "allen", "aller", "jedes", "jeder", "jede", "jederzeit", "mehr", "meist",
            "einige", "etwas", "nichts", "wenig", "viel", "viele", "der", "die", "das", "den", "dem",
            "des", "ein", "eine", "einer", "eines", "einem", "einen", "immer", "hier", "via"
        };
        for (String w : words) {
            STOPWORDS.add(w);
        }
    }

    private InsightDedupe() {
    }

    public static String coreText(String raw) {
        if (raw == null) {
            return "";
        }
        String s = stripLeadingMarkers(raw);
        if (GEN_PREFIX.matcher(s).find()) {
            int arrow = s.indexOf("->");
            if (arrow >= 0) {
                s = s.substring(arrow + 2);
            }
        }
        s = stripLeadingMarkers(s);
        s = s.replace("**", " ").replace("__", " ").replace("`", " ").replace("#", " ");
        s = stripLeadingNumbering(s);
        return WHITESPACE.matcher(s).replaceAll(" ").trim();
    }

    private static String stripLeadingMarkers(String s) {
        String current = s;
        while (true) {
            Matcher m = LEADING_MARKER.matcher(current);
            if (!m.find()) {
                return current;
            }
            String next = current.substring(m.end());
            if (next.length() == current.length()) {
                return current;
            }
            current = next;
        }
    }

    private static String stripLeadingNumbering(String s) {
        String current = s;
        while (true) {
            Matcher m = LEADING_NUMBERING.matcher(current);
            if (!m.find()) {
                return current;
            }
            String next = current.substring(m.end());
            if (next.length() == current.length()) {
                return current;
            }
            current = next;
        }
    }

    static List<String> tokens(String raw) {
        String s = coreText(raw).toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        Matcher m = WORD.matcher(s);
        while (m.find()) {
            String w = m.group();
            if (w.length() < 3) {
                continue;
            }
            if (STOPWORDS.contains(w)) {
                continue;
            }
            w = stem(w);
            if (w.length() < 3 || STOPWORDS.contains(w)) {
                continue;
            }
            out.add(w);
        }
        return out;
    }

    private static String stem(String t) {
        if (t.endsWith("ies") && t.length() > 4) {
            return t.substring(0, t.length() - 3) + "y";
        } else if (t.endsWith("ing") && t.length() > 5) {
            return t.substring(0, t.length() - 3);
        } else if (t.endsWith("ed") && t.length() > 4) {
            return t.substring(0, t.length() - 2);
        } else if (t.endsWith("es") && t.length() > 4) {
            return t.substring(0, t.length() - 2);
        } else if (t.endsWith("s") && !t.endsWith("ss") && t.length() > 3) {
            return t.substring(0, t.length() - 1);
        }
        return t;
    }

    public static String canonical(String raw) {
        List<String> toks = tokens(raw);
        StringBuilder sb = new StringBuilder();
        for (String t : toks) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(t);
        }
        return sb.toString();
    }

    public static boolean isDuplicate(String a, String b) {
        return isDuplicate(rep(a), rep(b));
    }

    public static boolean isDuplicate(String candidate, Collection<String> existing) {
        if (existing == null || existing.isEmpty()) {
            return false;
        }
        Rep c = rep(candidate);
        for (String e : existing) {
            if (isDuplicate(c, rep(e))) {
                return true;
            }
        }
        return false;
    }

    public static List<String> unique(Collection<String> texts) {
        List<String> out = new ArrayList<>();
        if (texts == null || texts.isEmpty()) {
            return out;
        }
        List<Rep> reps = new ArrayList<>();
        for (String t : texts) {
            Rep r = rep(t);
            boolean dup = false;
            for (Rep kept : reps) {
                if (isDuplicate(r, kept)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                out.add(t);
                reps.add(r);
            }
        }
        return out;
    }

    private static final class Rep {
        final String core;
        final String canonical;
        final Set<String> tokenSet;
        final Set<String> grams;

        Rep(String raw) {
            this.core = coreText(raw);
            this.canonical = canonical(raw);
            this.tokenSet = new HashSet<>();
            if (!canonical.isEmpty()) {
                String[] parts = canonical.split(" ");
                for (String p : parts) {
                    if (!p.isEmpty()) {
                        tokenSet.add(p);
                    }
                }
            }
            this.grams = charNgrams(canonical);
        }
    }

    private static Rep rep(String raw) {
        return new Rep(raw);
    }

    private static Set<String> charNgrams(String s) {
        Set<String> set = new HashSet<>();
        if (s == null || s.length() < 4) {
            return set;
        }
        for (int i = 0; i <= s.length() - 4; i++) {
            set.add(s.substring(i, i + 4));
        }
        return set;
    }

    private static boolean isDuplicate(Rep a, Rep b) {
        if (a.canonical.isEmpty() || b.canonical.isEmpty()) {
            return a.core.equalsIgnoreCase(b.core);
        }
        int inter = intersectionSize(a.tokenSet, b.tokenSet);
        int union = a.tokenSet.size() + b.tokenSet.size() - inter;
        double jaccard = union > 0 ? (double) inter / (double) union : 0.0;
        int minSize = Math.min(a.tokenSet.size(), b.tokenSet.size());
        double containment = minSize > 0 ? (double) inter / (double) minSize : 0.0;
        if (jaccard >= JACCARD_THRESHOLD
                || (containment >= CONTAINMENT_THRESHOLD && inter >= CONTAINMENT_MIN_INTERSECTION)) {
            return true;
        }
        if (a.grams.isEmpty() || b.grams.isEmpty()) {
            return false;
        }
        int nInter = intersectionSize(a.grams, b.grams);
        double cosine = (double) nInter / Math.sqrt((double) a.grams.size() * (double) b.grams.size());
        return cosine >= NGRAM_COSINE_THRESHOLD;
    }

    private static int intersectionSize(Set<String> a, Set<String> b) {
        Set<String> smaller = a.size() <= b.size() ? a : b;
        Set<String> larger = smaller == a ? b : a;
        int count = 0;
        for (String s : smaller) {
            if (larger.contains(s)) {
                count++;
            }
        }
        return count;
    }
}
