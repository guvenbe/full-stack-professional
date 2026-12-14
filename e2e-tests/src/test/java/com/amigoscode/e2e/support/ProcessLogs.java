package com.amigoscode.e2e.support;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class ProcessLogs {

    private ProcessLogs() {
    }

    /** The last {@code lines} lines of a log file, for error messages. */
    public static String tail(Path file, int lines) {
        try {
            List<String> all = Files.readAllLines(file);
            return String.join("\n", all.subList(Math.max(0, all.size() - lines), all.size()));
        } catch (Exception e) {
            return "(no log at " + file + ": " + e.getMessage() + ")";
        }
    }
}
