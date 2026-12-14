package com.amigoscode.assistant.course;

import java.util.List;

/**
 * One {@code <h2>} or {@code <h3>} section of a chapter, as plain text blocks
 * (a paragraph, a list item, a code block, a table cell...).
 */
public record ChapterSection(String chapterFile, String chapterTitle, String sectionId,
                             String sectionTitle, List<String> blocks) {
}
