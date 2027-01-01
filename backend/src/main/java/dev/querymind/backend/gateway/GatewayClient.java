package dev.querymind.backend.gateway;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.querymind.backend.BackendProperties;
import dev.querymind.backend.investigation.Start;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Talks to the query gateway, the only part that can open a customer database. */
@Component
public class GatewayClient {

    /** Worth trying again: the gateway or the database is busy or down. */
    public static class TryAgainException extends RuntimeException {
        public TryAgainException(String message) {
            super(message);
        }
    }

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json;
    private final BackendProperties properties;

    public GatewayClient(JsonMapper json, BackendProperties properties) {
        this.json = json;
        this.properties = properties;
    }

    /** The gateway's answer as it came. A refusal is an answer too. */
    public JsonNode query(Start who, String sql) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("companyId", who.companyId());
        body.put("userId", who.userId());
        body.put("role", who.role());
        body.put("dataSourceId", who.dataSourceId());
        body.put("investigationId", who.investigationId());
        body.put("sql", sql);
        JsonNode answer = send(request("/v1/queries").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build());
        String reason = answer.path("reason").asString("");
        if (reason.equals("BUSY") || reason.equals("DATABASE_DOWN")) {
            throw new TryAgainException(answer.path("message").asString());
        }
        if (!answer.has("status") || !answer.path("status").isString()) {
            throw new IllegalStateException("The gateway didn't accept the request.");
        }
        return answer;
    }

    /** Tables and columns this person's role may see. */
    public Map<String, List<String>> tables(Start who) {
        JsonNode answer = send(request("/v1/tables?companyId=" + encode(who.companyId())
                + "&dataSourceId=" + encode(who.dataSourceId()) + "&role=" + encode(who.role()))
                .GET().build());
        Map<String, List<String>> tables = new LinkedHashMap<>();
        if (answer.isArray()) { // otherwise this role has no access, so there is nothing to show
            answer.forEach(t -> tables.put(t.path("name").asString(),
                    t.path("columns").valueStream().map(JsonNode::asString).toList()));
        }
        return tables;
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(properties.gatewayUrl() + path))
                .timeout(Duration.ofSeconds(50)) // longer than the gateway's own limits
                .header("Authorization", "Bearer " + properties.gatewayToken());
    }

    private JsonNode send(HttpRequest request) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401) {
                throw new IllegalStateException("The gateway doesn't accept our token.");
            }
            if (response.statusCode() == 503 || response.statusCode() == 500) {
                throw new TryAgainException("The database can't be reached.");
            }
            return json.readTree(response.body());
        } catch (IOException e) {
            throw new TryAgainException("The query gateway can't be reached.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TryAgainException("The backend is stopping.");
        }
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }
}
