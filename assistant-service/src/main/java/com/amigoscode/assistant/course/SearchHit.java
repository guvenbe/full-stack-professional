package com.amigoscode.assistant.course;

/**
 * One retrieved chunk plus how it got there.
 *
 * @param semanticRank position in the vector (cosine) ranking, null if not in the top candidates
 * @param keywordRank  position in the full-text ranking, null if no keyword matched
 * @param score        RRF score for hybrid results; cosine distance for pure vector results;
 *                     ts_rank_cd for pure keyword results
 */
public record SearchHit(long id, String chapterFile, String chapterTitle, String sectionId,
                        String sectionTitle, String content,
                        Integer semanticRank, Integer keywordRank, double score) {

    public String title() {
        return chapterTitle + " › " + sectionTitle;
    }

    /** Deep link into the tutorial, relative to the tutorial folder. */
    public String url() {
        return sectionId == null || sectionId.isBlank() ? chapterFile : chapterFile + "#" + sectionId;
    }
}
