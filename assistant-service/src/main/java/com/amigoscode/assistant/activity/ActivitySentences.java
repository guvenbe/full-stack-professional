package com.amigoscode.assistant.activity;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Turns a structured event into a sentence, because embedding models understand sentences, not
 * enum constants. The wording deliberately includes the everyday words people will search with
 * ("left", "closed their account", "signed up", "joined") so a question like
 * "who left recently?" lands near CUSTOMER_DELETED. That trick is called document expansion.
 */
public final class ActivitySentences {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy")
            .withZone(ZoneOffset.UTC);

    private ActivitySentences() {
    }

    public static String describe(CustomerEvent e) {
        String who = who(e);
        String when = e.occurredAt() == null ? "" : " on " + DAY.format(e.occurredAt());
        return switch (e.type()) {
            case CUSTOMER_REGISTERED -> who + " signed up and joined as a new customer" + when
                    + ". A new account was registered.";
            case CUSTOMER_UPDATED -> who + " updated their profile details" + when
                    + ". The customer changed their name, email or other information.";
            case CUSTOMER_DELETED -> who + " closed their account and left" + when
                    + ". The customer was deleted and is no longer with us.";
        };
    }

    private static String who(CustomerEvent e) {
        String name = e.name() == null || e.name().isBlank() ? "Customer #" + e.customerId() : e.name();
        return e.email() == null || e.email().isBlank() ? name : name + " (" + e.email() + ")";
    }
}
