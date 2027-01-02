package dev.querymind.backend.definitions;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dev.querymind.backend.messages.Messages.Metric;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Each company's approved meaning of words such as "revenue", read from definitions/*.yaml. */
@Component
public class BusinessDefinitions {

    /** @param metrics the newest version of every metric */
    public record Company(String currency, String timeZone, List<Metric> metrics) {
    }

    private final Map<String, Company> companies = new ConcurrentHashMap<>();

    public Company of(String companyId) {
        return companies.computeIfAbsent(companyId, id -> {
            Map<String, Object> file = readYaml("definitions/" + id + ".yaml");
            return new Company((String) file.get("currency"), (String) file.get("time_zone"),
                    maps(file.get("metrics")).stream().map(BusinessDefinitions::newest).toList());
        });
    }

    private static Metric newest(Map<String, Object> metric) {
        List<Map<String, Object>> versions = maps(metric.get("versions"));
        for (int i = 0; i < versions.size(); i++) {
            if (!versions.get(i).get("version").equals(i + 1)) {
                throw new IllegalStateException("Number the versions of " + metric.get("name")
                        + " 1, 2, 3 and so on, and never remove one.");
            }
        }
        Map<String, Object> v = versions.getLast();
        return new Metric((String) metric.get("name"), strings(metric.get("also_called")),
                (Integer) v.get("version"), (String) v.get("meaning"), (String) v.get("table"),
                (String) v.get("only_rows_where"), (String) v.get("time_column"),
                (String) v.get("total"), (String) v.get("count_name"), (String) v.get("average_name"));
    }

    /** Names come from our own settings or from checked requests, never as a path. */
    static Map<String, Object> readYaml(String path) {
        ClassPathResource file = new ClassPathResource(path);
        if (path.contains("..") || !file.exists()) {
            throw new IllegalArgumentException("QueryMind has no file " + path);
        }
        try (InputStream in = file.getInputStream()) {
            return new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
        } catch (IOException e) {
            throw new IllegalStateException("Can't read " + path, e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        return (List<Map<String, Object>>) value;
    }

    @SuppressWarnings("unchecked")
    static List<String> strings(Object value) {
        return value == null ? List.of() : (List<String>) value;
    }
}
