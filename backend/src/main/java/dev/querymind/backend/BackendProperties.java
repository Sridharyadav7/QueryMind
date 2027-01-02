package dev.querymind.backend;

import java.net.URI;
import java.nio.file.Path;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings from application.yaml and the environment.
 *
 * @param apiToken     secret that callers send to prove they may use the backend
 * @param gatewayUrl   where the query gateway is
 * @param gatewayToken secret the gateway expects from us
 * @param temporal     host and port of Temporal
 * @param evidence     folder that keeps the result behind every number
 */
@Validated
@ConfigurationProperties("backend")
public record BackendProperties(
        @NotBlank String apiToken,
        @NotNull URI gatewayUrl,
        @NotBlank String gatewayToken,
        @NotBlank String temporal,
        @NotNull Path evidence) {

    /** Keeps secrets out of logs. */
    @Override
    public String toString() {
        return "BackendProperties[gatewayUrl=" + gatewayUrl + ", temporal=" + temporal + "]";
    }
}
