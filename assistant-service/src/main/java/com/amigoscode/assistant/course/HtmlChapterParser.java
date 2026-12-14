package com.amigoscode.assistant.course;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Turns one tutorial chapter (HTML) into sections of plain text.
 * <ul>
 *   <li>Only the lesson body counts ({@code article.lesson}); the hero, nav and scripts are chrome.</li>
 *   <li>Every {@code <h2>} starts a section; an {@code <h3>} starts a sub-section titled "H2 › H3".
 *       The heading's {@code id} becomes the deep link ({@code 05-transactions.html#rollback}).</li>
 *   <li>Noise is removed before reading text: SVG diagrams (their labels are fragments),
 *       quiz option buttons, and the nvim key-binding boxes.</li>
 * </ul>
 */
public class HtmlChapterParser {

    /** Elements whose text we keep, each one becomes one block. */
    private static final String BLOCKS = "h2, h3, p, li, pre, td, th, figcaption, summary, dt, dd, blockquote";
    /** If a block sits inside one of these, the outer one already carries its text. */
    private static final Set<String> CONTAINERS = Set.of("p", "li", "pre", "td", "th", "figcaption",
            "summary", "dt", "dd", "blockquote");

    public List<ChapterSection> parse(String chapterFile, String html) {
        Document doc = Jsoup.parse(html);
        String chapterTitle = chapterTitle(doc, chapterFile);

        Element lesson = doc.selectFirst("article.lesson");
        if (lesson == null) {
            lesson = doc.body();
        }
        lesson.select("svg, script, style, button, nav, aside, .callout.vim, kbd").remove();

        List<ChapterSection> sections = new ArrayList<>();
        String h2Id = "";
        String h2Title = "";
        String currentId = "";
        String currentTitle = "Introduction";
        List<String> blocks = new ArrayList<>();

        for (Element el : lesson.select(BLOCKS)) {
            if (insideAnotherBlock(el, lesson)) {
                continue;
            }
            switch (el.normalName()) {
                case "h2" -> {
                    flush(sections, chapterFile, chapterTitle, currentId, currentTitle, blocks);
                    h2Id = el.id();
                    h2Title = el.text();
                    currentId = h2Id;
                    currentTitle = h2Title;
                    blocks = new ArrayList<>();
                }
                case "h3" -> {
                    flush(sections, chapterFile, chapterTitle, currentId, currentTitle, blocks);
                    currentId = el.id().isBlank() ? h2Id : el.id();
                    currentTitle = h2Title.isBlank() ? el.text() : h2Title + " › " + el.text();
                    blocks = new ArrayList<>();
                }
                case "pre" -> addBlock(blocks, el.wholeText().strip());
                default -> addBlock(blocks, el.text());
            }
        }
        flush(sections, chapterFile, chapterTitle, currentId, currentTitle, blocks);
        return sections;
    }

    static String chapterTitle(Document doc, String chapterFile) {
        Element kicker = doc.selectFirst(".hero .kicker");
        Element h1 = doc.selectFirst("h1");
        String title = h1 != null ? h1.text() : doc.title();
        if (kicker != null && !kicker.text().isBlank()) {
            return kicker.text() + ": " + title;
        }
        return title.isBlank() ? chapterFile : title;
    }

    private static boolean insideAnotherBlock(Element el, Element root) {
        for (Element parent = el.parent(); parent != null && parent != root; parent = parent.parent()) {
            if (CONTAINERS.contains(parent.normalName())) {
                return true;
            }
        }
        return false;
    }

    private static void addBlock(List<String> blocks, String text) {
        if (text != null && !text.isBlank()) {
            blocks.add(text);
        }
    }

    private static void flush(List<ChapterSection> sections, String file, String chapterTitle,
                              String id, String title, List<String> blocks) {
        if (!blocks.isEmpty()) {
            sections.add(new ChapterSection(file, chapterTitle, id, title, List.copyOf(blocks)));
        }
    }
}
