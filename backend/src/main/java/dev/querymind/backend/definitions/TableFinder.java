package dev.querymind.backend.definitions;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import dev.querymind.backend.messages.Messages.Column;
import dev.querymind.backend.messages.Messages.Table;

/**
 * Picks the tables worth showing to the AI, even when a database has hundreds. A table scores
 * higher when it shares rare words with the text, and when it joins to the metric's own table.
 */
public final class TableFinder {

    public static final int MOST_TABLES = 12;
    private static final double JOINED_BONUS = 3;

    private TableFinder() {
    }

    /** Adds the plain-word descriptions to the tables this role may see. */
    @SuppressWarnings("unchecked")
    public static List<Table> describe(String dataSourceId, Map<String, List<String>> visible) {
        Map<String, Object> file = BusinessDefinitions.readYaml("tables/" + dataSourceId + ".yaml");
        return visible.entrySet().stream().map(table -> {
            Map<String, Object> words = (Map<String, Object>) file.getOrDefault(table.getKey(), Map.of());
            Map<String, Object> columns = (Map<String, Object>) words.getOrDefault("columns", Map.of());
            List<String> joins = BusinessDefinitions.strings(words.get("joins")).stream()
                    .filter(join -> visible.containsKey(join.split(" ")[0])).toList();
            return new Table(table.getKey(), (String) words.getOrDefault("about", ""),
                    table.getValue().stream()
                            .map(c -> new Column(c, (String) columns.getOrDefault(c, ""))).toList(),
                    joins);
        }).toList();
    }

    public static List<Table> find(List<Table> tables, String text, String metricTable) {
        Set<String> wanted = words(text);
        Map<String, Integer> tablesWithWord = new HashMap<>();
        Map<Table, Set<String>> wordsOf = new HashMap<>();
        for (Table table : tables) {
            Set<String> found = words(table.name() + " " + table.about() + " " + table.columns().stream()
                    .map(c -> c.name() + " " + c.about()).collect(Collectors.joining(" ")));
            wordsOf.put(table, found);
            found.forEach(word -> tablesWithWord.merge(word, 1, Integer::sum));
        }
        Map<Table, Double> score = new HashMap<>();
        for (Table table : tables) {
            double points = table.name().equals(metricTable) ? 1_000 : 0;
            if (joined(table, metricTable) || tables.stream()
                    .anyMatch(t -> t.name().equals(metricTable) && joined(t, table.name()))) {
                points += JOINED_BONUS;
            }
            for (String word : wordsOf.get(table)) {
                if (wanted.contains(word)) {
                    points += Math.log(1 + (double) tables.size() / tablesWithWord.get(word));
                }
            }
            score.put(table, points);
        }
        return tables.stream()
                .sorted(Comparator.comparing((Table t) -> score.get(t)).reversed()
                        .thenComparing(Table::name))
                .limit(MOST_TABLES).toList();
    }

    private static boolean joined(Table table, String other) {
        return table.joins().stream().anyMatch(join -> join.startsWith(other + " "));
    }

    /** Small letters, split at anything that isn't a letter, without a plural "s". */
    private static Set<String> words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}]+"))
                .filter(word -> word.length() > 2)
                .map(word -> word.endsWith("s") && word.length() > 3
                        ? word.substring(0, word.length() - 1) : word)
                .collect(Collectors.toCollection(HashSet::new));
    }
}
