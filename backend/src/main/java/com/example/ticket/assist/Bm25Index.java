package com.example.ticket.assist;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * 最小 BM25 倒排索引。中文不做分词，按“单字 + 相邻两字”切词：
 * 单字保证召回（“蓝屏”和“屏幕蓝了”也能沾上边），双字保证精度（“账号”比“账”“号”分开更有区分度）。
 * 英文和数字按连续串整体作为一个词，统一转小写。
 */
public class Bm25Index<T> {
    private static final double K1 = 1.2;
    private static final double B = 0.75;

    public record Hit<T>(T doc, double score) {
    }

    private final List<T> docs;
    private final List<Map<String, Integer>> termFreqs = new ArrayList<>();
    private final Map<String, Integer> docFreq = new HashMap<>();
    private final int[] lengths;
    private final double avgLength;

    public Bm25Index(List<T> docs, Function<T, String> text) {
        this.docs = List.copyOf(docs);
        this.lengths = new int[docs.size()];
        long total = 0;
        for (int i = 0; i < docs.size(); i++) {
            List<String> tokens = tokenize(text.apply(docs.get(i)));
            Map<String, Integer> tf = new HashMap<>();
            tokens.forEach(t -> tf.merge(t, 1, Integer::sum));
            tf.keySet().forEach(t -> docFreq.merge(t, 1, Integer::sum));
            termFreqs.add(tf);
            lengths[i] = tokens.size();
            total += tokens.size();
        }
        this.avgLength = docs.isEmpty() ? 0 : (double) total / docs.size();
    }

    public List<Hit<T>> search(String query, int topK) {
        List<String> terms = tokenize(query).stream().distinct().toList();
        List<Hit<T>> hits = new ArrayList<>();
        int n = docs.size();
        for (int i = 0; i < n; i++) {
            double score = 0;
            Map<String, Integer> tf = termFreqs.get(i);
            for (String term : terms) {
                Integer f = tf.get(term);
                if (f == null) {
                    continue;
                }
                int df = docFreq.get(term);
                double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
                score += idf * f * (K1 + 1) / (f + K1 * (1 - B + B * lengths[i] / avgLength));
            }
            if (score > 0) {
                hits.add(new Hit<>(docs.get(i), score));
            }
        }
        hits.sort(Comparator.comparingDouble((Hit<T> h) -> h.score()).reversed());
        return hits.subList(0, Math.min(topK, hits.size()));
    }

    static List<String> tokenize(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        String s = text.toLowerCase(Locale.ROOT);
        StringBuilder word = new StringBuilder();
        char prevHan = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isHan(c)) {
                flush(word, out);
                out.add(String.valueOf(c));
                if (prevHan != 0) {
                    out.add("" + prevHan + c);
                }
                prevHan = c;
            } else if (Character.isLetterOrDigit(c)) {
                word.append(c);
                prevHan = 0;
            } else {
                flush(word, out);
                prevHan = 0;
            }
        }
        flush(word, out);
        return out;
    }

    private static boolean isHan(char c) {
        return Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN;
    }

    private static void flush(StringBuilder word, List<String> out) {
        if (!word.isEmpty()) {
            out.add(word.toString());
            word.setLength(0);
        }
    }
}
