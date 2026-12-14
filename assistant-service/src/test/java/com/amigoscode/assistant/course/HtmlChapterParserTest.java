package com.amigoscode.assistant.course;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlChapterParserTest {

    private static final String HTML = """
            <!DOCTYPE html><html><head><title>Chapter 5 · Course</title></head><body>
            <section class="hero"><p class="kicker">Chapter 5</p><h1>Transactions, for real</h1>
              <p class="lede">Hero text is chrome, not lesson content.</p></section>
            <article class="lesson">
              <h2 id="why">Why a sign-up needs a transaction</h2>
              <p>Two inserts must <b>both</b> happen.</p>
              <figure class="diagram"><svg><text>Box label</text></svg><figcaption>The sign-up flow.</figcaption></figure>
              <h2 id="rollback">Rollback rules</h2>
              <ul><li><p>Unchecked: rolled back.</p></li><li>Checked: committed!</li></ul>
              <div class="callout vim"><p class="t">In nvim</p><ul><li><kbd>Space</kbd> ff</li></ul></div>
              <div class="quiz"><p class="q">Which exception rolls back?</p><button>IOException</button></div>
              <h3 id="rollback-for">rollbackFor</h3>
              <pre><code>@Transactional(rollbackFor = Exception.class)
            void signUp() {}</code></pre>
              <h3>No id here</h3>
              <p>Falls back to the parent's id.</p>
            </article>
            <script>console.log('ignored')</script>
            </body></html>
            """;

    private final List<ChapterSection> sections = new HtmlChapterParser().parse("05-transactions.html", HTML);

    @Test
    void titleComesFromKickerAndH1() {
        assertThat(sections).allSatisfy(s -> {
            assertThat(s.chapterTitle()).isEqualTo("Chapter 5: Transactions, for real");
            assertThat(s.chapterFile()).isEqualTo("05-transactions.html");
        });
    }

    @Test
    void splitsOnH2AndH3WithDeepLinkIds() {
        assertThat(sections).extracting(ChapterSection::sectionId)
                .containsExactly("why", "rollback", "rollback-for", "rollback");
        assertThat(sections).extracting(ChapterSection::sectionTitle).containsExactly(
                "Why a sign-up needs a transaction", "Rollback rules",
                "Rollback rules › rollbackFor", "Rollback rules › No id here");
    }

    @Test
    void keepsLessonTextAndDropsChrome() {
        assertThat(sections.get(0).blocks()).containsExactly("Two inserts must both happen.", "The sign-up flow.");
        // nested <p> inside <li> is read once, through the <li>
        assertThat(sections.get(1).blocks()).containsExactly("Unchecked: rolled back.", "Checked: committed!",
                "Which exception rolls back?");

        String everything = sections.toString();
        assertThat(everything).doesNotContain("Hero text", "Box label", "In nvim", "IOException", "console.log");
    }

    @Test
    void codeBlocksKeepTheirLineBreaks() {
        assertThat(sections.get(2).blocks()).singleElement().asString()
                .isEqualTo("@Transactional(rollbackFor = Exception.class)\nvoid signUp() {}");
    }

    @Test
    void parsesEveryRealChapterIntoSections() throws Exception {
        Path corpus = Path.of("../tutorial");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(corpus), "tutorial folder not found");
        var parser = new HtmlChapterParser();
        for (Path file : CourseIngestService.listChapters(corpus)) {
            var parsed = parser.parse(file.getFileName().toString(), Files.readString(file));
            assertThat(parsed).as(file.toString()).isNotEmpty();
            assertThat(parsed).as(file.toString()).allSatisfy(s -> assertThat(s.blocks()).isNotEmpty());
        }
    }
}
