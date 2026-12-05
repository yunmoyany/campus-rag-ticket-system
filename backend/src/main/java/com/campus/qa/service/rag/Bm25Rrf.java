package com.campus.qa.service.rag;

import java.util.*;
import java.util.regex.Pattern;

/** Small-corpus BM25 and reciprocal rank fusion, calculated per search. */
final class Bm25Rrf {
    private static final Pattern TOKENS = Pattern.compile("[\\p{IsHan}]+|[a-z0-9]+");
    private Bm25Rrf() {}

    static List<Double> scores(String question, List<Retriever.ScoredChunk> items) {
        Set<String> query = new HashSet<>(tokens(question));
        List<Map<String, Integer>> frequencies = new ArrayList<>();
        Map<String, Integer> documentFrequency = new HashMap<>();
        double totalLength = 0;
        for (var item : items) {
            List<String> words = tokens(item.getContent());
            totalLength += words.size();
            Map<String, Integer> counts = new HashMap<>();
            for (String word : words) counts.merge(word, 1, Integer::sum);
            frequencies.add(counts);
            for (String term : query) if (counts.containsKey(term)) documentFrequency.merge(term, 1, Integer::sum);
        }
        double avgLength = items.isEmpty() ? 0 : totalLength / items.size();
        List<Double> result = new ArrayList<>();
        for (var counts : frequencies) {
            double score = 0;
            int length = counts.values().stream().mapToInt(Integer::intValue).sum();
            for (String term : query) {
                int tf = counts.getOrDefault(term, 0);
                if (tf == 0) continue;
                int df = documentFrequency.get(term);
                double idf = Math.log(1 + (items.size() - df + 0.5) / (df + 0.5));
                double norm = avgLength == 0 ? 1 : 1 - 0.75 + 0.75 * length / avgLength;
                score += idf * tf * 2.2 / (tf + 1.2 * norm);
            }
            result.add(score);
        }
        return result;
    }

    static void fuse(List<Retriever.ScoredChunk> items, List<Double> lexical) {
        List<Integer> vectorOrder = new ArrayList<>(), lexicalOrder = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).getVectorScore() > 0) vectorOrder.add(i);
            if (lexical.get(i) > 0) lexicalOrder.add(i);
        }
        vectorOrder.sort(Comparator.comparingDouble((Integer i) -> items.get(i).getVectorScore()).reversed());
        lexicalOrder.sort(Comparator.comparingDouble((Integer i) -> lexical.get(i)).reversed());
        double[] fused = new double[items.size()];
        addRanks(vectorOrder, fused, i -> items.get(i).getVectorScore());
        addRanks(lexicalOrder, fused, lexical::get);
        for (int i = 0; i < items.size(); i++) {
            items.get(i).setKeywordScore(lexical.get(i));
            items.get(i).setFinalScore(fused[i]);
        }
        items.removeIf(item -> item.getFinalScore() == 0);
    }

    private static void addRanks(List<Integer> order, double[] result, java.util.function.IntToDoubleFunction score) {
        int rank = 0;
        double previous = Double.NaN;
        for (int i = 0; i < order.size(); i++) {
            int index = order.get(i);
            double current = score.applyAsDouble(index);
            if (i == 0 || Double.compare(current, previous) != 0) rank = i + 1;
            result[index] += 1.0 / (60 + rank);
            previous = current;
        }
    }

    private static List<String> tokens(String text) {
        List<String> result = new ArrayList<>();
        var matcher = TOKENS.matcher(Objects.toString(text, "").toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String word = matcher.group();
            if (Character.UnicodeScript.of(word.codePointAt(0)) == Character.UnicodeScript.HAN) {
                if (word.length() == 1) result.add(word);
                else for (int i = 0; i < word.length() - 1; i++) result.add(word.substring(i, i + 2));
            } else result.add(word);
        }
        return result;
    }
}
