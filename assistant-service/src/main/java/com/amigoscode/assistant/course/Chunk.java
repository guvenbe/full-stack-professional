package com.amigoscode.assistant.course;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * A retrievable piece of a chapter. {@link #embeddingText()} is what we embed: the titles are
 * prepended so that a chunk from the middle of a long section still "knows" what it is about.
 */
public record Chunk(String chapterFile, String chapterTitle, String sectionId, String sectionTitle,
                    int chunkIndex, String content) {

    public String embeddingText() {
        return chapterTitle + " · " + sectionTitle + "\n" + content;
    }

    /** Identity of the chunk's content: same file + section + text = same hash = nothing to do. */
    public String contentHash() {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update((chapterFile + "\n" + sectionId + "\n" + chunkIndex + "\n").getBytes(StandardCharsets.UTF_8));
            sha.update(embeddingText().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
