package com.amigoscode.assistant.course;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Structure-aware chunking: sections never mix (a chunk belongs to exactly one heading), blocks
 * (paragraphs, list items, code) are packed together up to {@code targetTokens}, and a long
 * section is split into several chunks that overlap by {@code overlapTokens} so a sentence cut
 * at a boundary still appears whole in one of them.
 * <p>
 * Tokens are ESTIMATED as words x 4/3 (English averages ~0.75 words per token). That's plenty
 * for sizing chunks; we never need the exact count here.
 * <p>
 * Note: all-MiniLM-L6-v2 only looks at the first 256 word pieces of a text. Text past that still
 * helps the full-text half of hybrid search, and we put the titles first so they are always seen.
 */
public class Chunker {

    private final int targetTokens;
    private final int maxTokens;
    private final int overlapTokens;

    public Chunker(int targetTokens, int maxTokens, int overlapTokens) {
        if (targetTokens <= 0 || maxTokens < targetTokens || overlapTokens < 0 || overlapTokens >= targetTokens) {
            throw new IllegalArgumentException("need 0 < target <= max and 0 <= overlap < target");
        }
        this.targetTokens = targetTokens;
        this.maxTokens = maxTokens;
        this.overlapTokens = overlapTokens;
    }

    public static int estimateTokens(String text) {
        String trimmed = text.strip();
        if (trimmed.isEmpty()) {
            return 0;
        }
        int words = trimmed.split("\\s+").length;
        return (int) Math.ceil(words * 4.0 / 3.0);
    }

    public List<Chunk> chunk(ChapterSection section) {
        List<String> pieces = new ArrayList<>();
        // 1) blocks bigger than maxTokens (a huge code listing) are cut into word windows first
        for (String block : section.blocks()) {
            if (estimateTokens(block) > maxTokens) {
                pieces.addAll(splitWords(block, wordsFor(targetTokens)));
            } else {
                pieces.add(block);
            }
        }

        // 2) greedy packing up to the target, starting each new chunk with the previous one's tail
        List<String> texts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int currentTokens = 0;
        for (String piece : pieces) {
            int pieceTokens = estimateTokens(piece);
            if (currentTokens > 0 && currentTokens + pieceTokens > targetTokens) {
                texts.add(current.toString());
                String overlap = tail(current.toString(), wordsFor(overlapTokens));
                current = new StringBuilder(overlap);
                currentTokens = estimateTokens(overlap);
            }
            if (!current.isEmpty()) {
                current.append('\n');
            }
            current.append(piece);
            currentTokens += pieceTokens;
        }
        if (currentTokens > 0) {
            texts.add(current.toString());
        }

        List<Chunk> chunks = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            chunks.add(new Chunk(section.chapterFile(), section.chapterTitle(), section.sectionId(),
                    section.sectionTitle(), i, texts.get(i)));
        }
        return chunks;
    }

    private static int wordsFor(int tokens) {
        return (int) Math.floor(tokens * 3.0 / 4.0);
    }

    private static List<String> splitWords(String text, int wordsPerPiece) {
        String[] words = text.strip().split("\\s+");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < words.length; i += wordsPerPiece) {
            out.add(String.join(" ", Arrays.copyOfRange(words, i, Math.min(words.length, i + wordsPerPiece))));
        }
        return out;
    }

    private static String tail(String text, int words) {
        if (words == 0) {
            return "";
        }
        String[] all = text.strip().split("\\s+");
        return String.join(" ", Arrays.copyOfRange(all, Math.max(0, all.length - words), all.length));
    }
}
