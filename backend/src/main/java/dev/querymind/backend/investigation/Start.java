package dev.querymind.backend.investigation;

/** Who asked what. The role comes from the person's sign-in and never from the AI. */
public record Start(String investigationId, String companyId, String userId, String role,
        String dataSourceId, String question) {
}
