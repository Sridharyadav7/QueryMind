package dev.querymind.gateway.access;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import dev.querymind.gateway.GatewayProperties;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Which tables and columns each role may see, read from access-policy.yaml. */
@Component
public class AccessPolicy {

    /** data source, then role, then "schema.table", then columns */
    private final Map<String, Map<String, Map<String, List<String>>>> rules;

    public AccessPolicy(GatewayProperties properties) throws IOException {
        try (InputStream file = properties.policy().getInputStream()) {
            rules = new Yaml(new SafeConstructor(new LoaderOptions())).load(file);
        }
        if (rules == null) {
            throw new IllegalStateException("The access policy is empty: " + properties.policy());
        }
        rules.forEach((source, roles) -> roles.forEach((role, tables) -> tables.keySet().forEach(t -> {
            if (t.chars().filter(c -> c == '.').count() != 1) {
                throw new IllegalStateException("Write tables as schema.table in the access policy: " + t);
            }
        })));
    }

    /** @return the allowed columns by "schema.table", or empty if the role has no access at all */
    public Optional<Map<String, List<String>>> allowed(String dataSourceId, String role) {
        return Optional.ofNullable(rules.getOrDefault(dataSourceId, Map.of()).get(role));
    }
}
