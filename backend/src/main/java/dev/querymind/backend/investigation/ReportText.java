package dev.querymind.backend.investigation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.querymind.backend.messages.Messages.Figure;

/**
 * Turns the AI's wording into report text. The AI writes {total_later} where a number belongs, and
 * this puts the checked figure there. A number the AI typed itself is never accepted.
 */
record ReportText(String text, List<String> problems) {

    private static final int LONGEST = 1_500;
    private static final Pattern PLACE = Pattern.compile("\\{([a-z0-9_.]+)(\\|size)?}");
    private static final Pattern CAUSE = Pattern.compile(
            "\\b(caused?|causes|causing|because|due to|led to|result(ed|s)? (of|in|from)|drove|driven by)\\b",
            Pattern.CASE_INSENSITIVE);

    static ReportText fill(String template, Map<String, Figure> figures) {
        List<String> problems = new ArrayList<>();
        if (template == null || template.isBlank()) {
            return new ReportText("", List.of("The text is empty."));
        }
        if (template.length() > LONGEST) {
            problems.add("The text is longer than " + LONGEST + " characters.");
        }
        String words = PLACE.matcher(template).replaceAll("");
        if (words.chars().anyMatch(Character::isDigit)) {
            problems.add("The text contains a typed number. Use a figure in {braces} instead.");
        }
        if (words.contains("{") || words.contains("}")) {
            problems.add("The text has a {brace} that isn't a figure's name.");
        }
        Matcher cause = CAUSE.matcher(words);
        if (cause.find()) {
            problems.add("The text says \"" + cause.group() + "\". The data shows what accounts for a "
                    + "change, not what caused it, so say \"accounts for\".");
        }
        String text = PLACE.matcher(template).replaceAll(place -> {
            Figure figure = figures.get(place.group(1));
            if (figure == null) {
                problems.add("There is no figure named " + place.group(1) + ".");
                return "";
            }
            boolean size = place.group(2) != null;
            return Matcher.quoteReplacement(
                    size && figure.shown().startsWith("-") ? figure.shown().substring(1) : figure.shown());
        });
        return new ReportText(text, problems);
    }
}
