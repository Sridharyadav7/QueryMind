package dev.querymind.gateway.datasource;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import dev.querymind.gateway.GatewayProperties;
import dev.querymind.gateway.GatewayProperties.DataSourceSettings;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The customer databases the gateway knows. Their passwords are stored encrypted. */
@Component
public class DataSourceRegistry {

    private record Stored(String url, String username, byte[] passwordEncrypted) {
    }

    private final JdbcClient db;
    private final PasswordCipher cipher;
    private final GatewayProperties properties;
    private final Map<String, CustomerDatabase> open = new ConcurrentHashMap<>();

    public DataSourceRegistry(JdbcClient db, PasswordCipher cipher, GatewayProperties properties) {
        this.db = db;
        this.cipher = cipher;
        this.properties = properties;
    }

    @PostConstruct
    void registerFromSettings() {
        for (DataSourceSettings s : Optional.ofNullable(properties.dataSources()).orElse(List.of())) {
            db.sql("""
                    INSERT INTO data_source (id, company_id, url, username, password_encrypted)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET company_id = excluded.company_id,
                        url = excluded.url, username = excluded.username,
                        password_encrypted = excluded.password_encrypted
                    """)
                    .params(s.id(), s.companyId(), s.url(), s.username(),
                            cipher.encrypt(s.password(), s.id()))
                    .update();
        }
    }

    /** Finds a database only if it belongs to this company. */
    public Optional<CustomerDatabase> find(String companyId, String id) {
        return db.sql("SELECT url, username, password_encrypted FROM data_source "
                        + "WHERE company_id = ? AND id = ?")
                .params(companyId, id)
                .query((row, n) -> new Stored(row.getString(1), row.getString(2), row.getBytes(3)))
                .optional()
                .map(s -> open.computeIfAbsent(id, key -> new CustomerDatabase(id, s.url(), s.username(),
                        cipher.decrypt(s.passwordEncrypted(), id), properties.limits(),
                        freeTextColumns(id))));
    }

    private Set<String> freeTextColumns(String id) {
        return properties.dataSources().stream().filter(s -> s.id().equals(id))
                .flatMap(s -> s.freeTextColumns().stream()).collect(Collectors.toSet());
    }

    @PreDestroy
    void closeAll() {
        open.values().forEach(CustomerDatabase::close);
    }
}
