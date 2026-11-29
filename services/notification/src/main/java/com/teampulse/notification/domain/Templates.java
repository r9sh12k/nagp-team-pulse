package com.teampulse.notification.domain;

import java.util.Map;

/**
 * Message templates (English at launch, i18n-ready: one place to swap for message bundles, A10).
 * Templates never include wellness quantities of other people; personal values appear only in the
 * recipient's own messages.
 */
public final class Templates {

    private Templates() {
    }

    /** A rendered message. */
    public record Message(String title, String body) {
    }

    public static Message render(NotificationType type, Map<String, String> p) {
        return switch (type) {
            case REMINDER -> new Message("Time for your " + label(p, "activity") + " habit",
                    "A gentle reminder: you have not logged " + label(p, "activity") + " today yet.");
            case STREAK_MILESTONE -> new Message(p.get("milestone") + "-day streak!",
                    "You kept your " + label(p, "activity") + " habit going for " + p.get("milestone") + " periods in a row.");
            case BADGE_AWARDED -> new Message("New badge: " + p.get("badge"),
                    "Congratulations, you earned the \"" + p.get("badge") + "\" badge.");
            case CHALLENGE_PUBLISHED -> new Message("New challenge: " + p.get("challenge"),
                    "A new team challenge is open for you. Join to help your team.");
            case CHALLENGE_PROGRESS -> new Message(p.get("percent") + "% of your challenge goal",
                    "You reached " + p.get("percent") + "% of your goal in \"" + p.get("challenge") + "\". Keep going!");
            case CHALLENGE_COMPLETED -> new Message("Your team made the podium!",
                    "\"" + p.get("challenge") + "\" has ended and your team finished in the top three.");
        };
    }

    private static String label(Map<String, String> p, String key) {
        String value = p.getOrDefault(key, "wellness");
        return value.toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }
}
