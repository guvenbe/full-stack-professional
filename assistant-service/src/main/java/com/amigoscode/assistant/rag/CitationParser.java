package com.amigoscode.assistant.rag;

import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the source numbers an answer cites: "[2]", "[1][3]", "[1, 4]" and "[2-3]".
 * Numbers outside 1..sourceCount are dropped: a citation to a source that doesn't exist is a
 * hallucinated citation, and the UI should not render a link for it.
 */
public final class CitationParser {

    private static final Pattern BRACKETS = Pattern.compile("\\[(\\d+(?:\\s*[-,–]\\s*\\d+)*)]");
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private CitationParser() {
    }

    public static Set<Integer> cited(String answer, int sourceCount) {
        Set<Integer> result = new TreeSet<>();
        if (answer == null) {
            return result;
        }
        Matcher brackets = BRACKETS.matcher(answer);
        while (brackets.find()) {
            String inside = brackets.group(1);
            for (String part : inside.split("\\s*,\\s*")) {
                String[] range = part.split("\\s*[-–]\\s*");
                if (range.length == 2) {
                    int from = Integer.parseInt(range[0]);
                    int to = Integer.parseInt(range[1]);
                    for (int n = Math.min(from, to); n <= Math.max(from, to) && n - from < 50; n++) {
                        add(result, n, sourceCount);
                    }
                } else {
                    Matcher m = NUMBER.matcher(part);
                    if (m.find()) {
                        add(result, Integer.parseInt(m.group()), sourceCount);
                    }
                }
            }
        }
        return result;
    }

    private static void add(Set<Integer> result, int n, int sourceCount) {
        if (n >= 1 && n <= sourceCount) {
            result.add(n);
        }
    }
}
