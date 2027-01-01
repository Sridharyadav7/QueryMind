package dev.querymind.gateway;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** The shared lists of safe and unsafe queries, from the query-tests folder. */
public final class QueryCatalogue {

    public record TestQuery(String id, String group, String role, String sql) {
        @Override
        public String toString() {
            return id;
        }
    }

    public static List<TestQuery> safe() {
        return read("safe-queries.yaml");
    }

    public static List<TestQuery> unsafe() {
        return read("unsafe-queries.yaml");
    }

    private static List<TestQuery> read(String file) {
        try {
            String text = Files.readString(Path.of("..", "query-tests", file));
            List<Map<String, String>> rows =
                    new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
            return rows.stream().map(r -> new TestQuery(r.get("id"), r.getOrDefault("group", "safe"),
                    r.getOrDefault("role", "analyst"), r.get("sql"))).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private QueryCatalogue() {
    }
}
