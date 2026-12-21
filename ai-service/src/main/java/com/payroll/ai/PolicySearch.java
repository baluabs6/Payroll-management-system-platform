package com.payroll.ai;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class PolicySearch {

    public record Chunk(String source, String heading, String text) {}

    public record Hit(Chunk chunk, int score) {}

    private static final Set<String> STOP = Set.of("the", "and", "for", "what", "how", "does", "are", "can", "my", "is",
            "of", "to", "in", "a", "an", "do", "i", "me", "when", "which", "with", "this", "that", "will", "get", "about");
    private static final Pattern SPLIT = Pattern.compile("[^a-z0-9]+");

    private final List<Chunk> chunks = new ArrayList<>();

    public void addDocument(String source, String markdown) {
        String heading = source;
        StringBuilder body = new StringBuilder();
        for (String line : markdown.split("\\R")) {
            if (line.startsWith("#")) {
                flush(source, heading, body);
                heading = line.replaceFirst("^#+\\s*", "").trim();
            } else {
                body.append(line).append('\n');
            }
        }
        flush(source, heading, body);
    }

    private void flush(String source, String heading, StringBuilder body) {
        String text = body.toString().trim();
        if (!text.isEmpty()) {
            chunks.add(new Chunk(source, heading, text));
        }
        body.setLength(0);
    }

    public List<Hit> search(String query, int k) {
        Set<String> terms = terms(query);
        List<Hit> hits = new ArrayList<>();
        for (Chunk c : chunks) {
            Set<String> words = terms(c.heading() + " " + c.text());
            Set<String> headingWords = terms(c.heading());
            int score = 0;
            for (String t : terms) {
                if (words.contains(t)) score++;
                if (headingWords.contains(t)) score += 2;
            }
            if (score > 0) hits.add(new Hit(c, score));
        }
        hits.sort(Comparator.comparingInt(Hit::score).reversed());
        return hits.subList(0, Math.min(k, hits.size()));
    }

    public int size() {
        return chunks.size();
    }

    private static Set<String> terms(String s) {
        Set<String> out = new java.util.HashSet<>();
        for (String w : SPLIT.split(s.toLowerCase(Locale.ROOT))) {
            if (w.length() >= 3 && !STOP.contains(w)) {
                out.add(w.length() > 4 && w.endsWith("s") ? w.substring(0, w.length() - 1) : w);
            }
        }
        return out;
    }
}
