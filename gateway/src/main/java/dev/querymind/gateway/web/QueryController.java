package dev.querymind.gateway.web;

import java.util.List;
import java.util.Map;

import dev.querymind.gateway.QueryFailedException;
import dev.querymind.gateway.QueryRequest;
import dev.querymind.gateway.QueryResponse;
import dev.querymind.gateway.QueryService;
import dev.querymind.gateway.RefusedException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class QueryController {

    private final QueryService queries;

    QueryController(QueryService queries) {
        this.queries = queries;
    }

    @PostMapping("/v1/queries")
    ResponseEntity<QueryResponse> run(@Valid @RequestBody QueryRequest request) {
        QueryResponse response = queries.run(request);
        HttpStatus status = switch (response.reason()) {
            case null -> HttpStatus.OK;
            case "NO_ACCESS", "NOT_ALLOWED_OR_UNKNOWN" -> HttpStatus.FORBIDDEN;
            case "BUSY" -> HttpStatus.TOO_MANY_REQUESTS;
            case "TIMED_OUT" -> HttpStatus.GATEWAY_TIMEOUT;
            case "DATABASE_DOWN" -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.UNPROCESSABLE_CONTENT;
        };
        return ResponseEntity.status(status).body(response);
    }

    /** The tables and columns a role may see, so the AI only hears about those. */
    @GetMapping("/v1/tables")
    List<QueryService.VisibleTable> tables(@RequestParam String companyId,
            @RequestParam String dataSourceId, @RequestParam String role) {
        return queries.tables(companyId, dataSourceId, role);
    }

    @ExceptionHandler
    ResponseEntity<Map<String, String>> refused(RefusedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler
    ResponseEntity<Map<String, String>> failed(QueryFailedException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("message", e.getMessage()));
    }
}
