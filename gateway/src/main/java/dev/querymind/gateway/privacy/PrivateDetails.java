package dev.querymind.gateway.privacy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Hides names, emails, phone numbers and the like in text that people typed, such as reviews.
 *
 * <p>No list of names is ever complete, so this works the other way round: only words on a list of
 * ordinary words get through. It sometimes hides a harmless word, which is the safe mistake.
 */
public final class PrivateDetails {

    public static final String HIDDEN = "[hidden]";

    private static final Set<String> ORDINARY = readWords();
    /** Ordinary in small letters, but perhaps a person with a capital letter. */
    private static final Set<String> ALSO_NAMES = Set.of("will", "may");

    /** Emails, links and handles: anything with an @, a slash or a dot inside it. */
    private static final Pattern ADDRESS =
            Pattern.compile("\\S*@\\S*|\\S+/\\S*|\\S*[^\\s.]\\.[^\\s.]\\S*");
    /** Five or more digits, however they are spaced out: phones, cards, order and ID numbers. */
    private static final Pattern LONG_NUMBER = Pattern.compile("[+(]*\\p{Nd}(?:[\\s().\\-]*\\p{Nd}){4,}");
    private static final Pattern WORD =
            Pattern.compile("[\\p{L}\\p{M}\\p{Nd}]+(?:['\u2019][\\p{L}\\p{M}]+)*");
    private static final Pattern REPEATED =
            Pattern.compile("\\[hidden](?:[\\s\\-]*\\[hidden])+");

    private PrivateDetails() {
    }

    public static String hide(String text) {
        // Phones first, because "98765.43210" would also look like a web address.
        String safe = LONG_NUMBER.matcher(text).replaceAll(Matcher.quoteReplacement(HIDDEN));
        safe = ADDRESS.matcher(safe).replaceAll(Matcher.quoteReplacement(HIDDEN));
        StringBuilder out = new StringBuilder();
        for (String part : safe.splitWithDelimiters(Pattern.quote(HIDDEN), 0)) {
            out.append(part.equals(HIDDEN) ? part : WORD.matcher(part).replaceAll(
                    word -> Matcher.quoteReplacement(isOrdinary(word.group()) ? word.group() : HIDDEN)));
        }
        return REPEATED.matcher(out).replaceAll(Matcher.quoteReplacement(HIDDEN));
    }

    private static boolean isOrdinary(String word) {
        if (word.chars().allMatch(Character::isDigit)) {
            return true; // short numbers, such as a shoe size
        }
        return ALSO_NAMES.contains(word)
                || ORDINARY.contains(word.toLowerCase(Locale.ROOT).replace('\u2019', '\''));
    }

    private static Set<String> readWords() {
        try (BufferedReader file = new BufferedReader(new InputStreamReader(Objects.requireNonNull(
                PrivateDetails.class.getResourceAsStream("/ordinary-words.txt")),
                StandardCharsets.UTF_8))) {
            return file.lines().filter(line -> !line.startsWith("#"))
                    .flatMap(line -> Arrays.stream(line.trim().split("\\s+")))
                    .filter(word -> !word.isEmpty()).collect(Collectors.toUnmodifiableSet());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
