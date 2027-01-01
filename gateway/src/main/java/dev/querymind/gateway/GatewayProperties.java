package dev.querymind.gateway;

import java.time.Duration;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;
import org.springframework.validation.annotation.Validated;

/**
 * Settings from application.yaml and the environment.
 *
 * @param apiToken    secret the backend sends to prove it may call the gateway
 * @param masterKey   base64 of 32 random bytes; encrypts database passwords
 * @param policy      file that says which role may see which tables and columns
 * @param dataSources customer databases to register when the gateway starts
 */
@Validated
@ConfigurationProperties("gateway")
public record GatewayProperties(
        @NotBlank String apiToken,
        @NotBlank String masterKey,
        @NotNull Resource policy,
        @Valid @NotNull Limits limits,
        @Valid List<DataSourceSettings> dataSources) {

    /** Limits that protect the customer's database and the gateway itself. */
    public record Limits(
            @NotNull Duration queryTime,
            @Min(1) int rows,
            @Min(1) int resultMegabytes,
            @Min(1) int queriesAtOnce,
            @NotNull Duration waitForTurn) {
    }

    /** @param freeTextColumns columns people type into, as schema.table.column */
    public record DataSourceSettings(
            @NotBlank String id,
            @NotBlank String companyId,
            @NotBlank String url,
            @NotBlank String username,
            @NotBlank String password,
            List<String> freeTextColumns) {

        public DataSourceSettings {
            freeTextColumns = freeTextColumns == null ? List.of() : List.copyOf(freeTextColumns);
        }
    }

    /** Keeps secrets out of logs. */
    @Override
    public String toString() {
        return "GatewayProperties[limits=" + limits + "]";
    }
}
