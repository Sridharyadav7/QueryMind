package dev.querymind.gateway;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A request from the backend. The backend has already worked out who the person is; the role must
 * never come from the AI.
 *
 * @param investigationId which investigation this query belongs to, if any
 */
public record QueryRequest(
        @NotNull @Pattern(regexp = ID) String companyId,
        @NotNull @Pattern(regexp = ID) String userId,
        @NotNull @Pattern(regexp = ID) String role,
        @NotNull @Pattern(regexp = ID) String dataSourceId,
        @Pattern(regexp = ID) String investigationId,
        @NotNull @Size(max = 100_000) String sql) {

    private static final String ID = "[A-Za-z0-9._@-]{1,100}";
}
