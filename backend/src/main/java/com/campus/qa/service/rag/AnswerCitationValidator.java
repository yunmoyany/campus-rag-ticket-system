package com.campus.qa.service.rag;

import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ArrayList;

/** Checks source numbering only; factual correctness still requires source review. */
public final class AnswerCitationValidator {
    private AnswerCitationValidator() {}
    private static final Pattern CITATION = Pattern.compile("\\[\\s*来源\\s*[:：]\\s*([^\\]]*)\\]");
    private static final Pattern ORIGINAL_CITATION = Pattern.compile("[\\[【]\\s*来源\\s*[:：]\\s*([^\\]】]*)[\\]】]");
    public static boolean valid(String answer, int sourceCount) {
        if (answer == null || sourceCount < 1) return false;
        String normalized = answer.replace('【', '[').replace('】', ']');
        var matcher = CITATION.matcher(normalized);
        boolean found = false;
        while (matcher.find()) {
            String number = matcher.group(1).trim();
            if (!number.matches("[0-9]+")) return false;
            try {
                int index = Integer.parseInt(number);
                if (index < 1 || index > sourceCount) return false;
            } catch (NumberFormatException e) { return false; }
            found = true;
        }
        return found && !CITATION.matcher(normalized).replaceAll("").contains("[来源");
    }

    public record SelectedCitations(String answer, List<Retriever.ScoredChunk> references) {}

    /** Select cited chunks in first-use order and renumber the answer to match. */
    public static SelectedCitations select(String answer, List<Retriever.ScoredChunk> sources) {
        if (!valid(answer, sources.size())) throw new IllegalArgumentException("Invalid citations");
        var matcher = ORIGINAL_CITATION.matcher(answer);
        var indices = new LinkedHashMap<Integer, Integer>();
        var selected = new ArrayList<Retriever.ScoredChunk>();
        var rewritten = new StringBuffer();
        while (matcher.find()) {
            int original = Integer.parseInt(matcher.group(1).trim());
            if (!indices.containsKey(original)) {
                indices.put(original, indices.size() + 1);
                selected.add(sources.get(original - 1));
            }
            matcher.appendReplacement(rewritten, Matcher.quoteReplacement("[来源: " + indices.get(original) + "]"));
        }
        matcher.appendTail(rewritten);
        return new SelectedCitations(rewritten.toString(), List.copyOf(selected));
    }
}
