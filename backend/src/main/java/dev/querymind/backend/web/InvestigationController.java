package dev.querymind.backend.web;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import dev.querymind.backend.investigation.InvestigationWorkflow;
import dev.querymind.backend.investigation.Start;
import dev.querymind.backend.store.EvidenceStore;
import dev.querymind.backend.store.InvestigationStore;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowNotFoundException;
import io.temporal.client.WorkflowOptions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** Ask a question, follow its progress, answer a clarifying question, and open the evidence. */
@RestController
@RequestMapping("/v1/investigations")
class InvestigationController {

    private static final String ID = "[A-Za-z0-9_@-][A-Za-z0-9._@-]{0,99}";

    /** Until stage 5 adds sign-in, we trust the caller to say who the person is. */
    record Question(
            @NotNull @Pattern(regexp = ID) String companyId,
            @NotNull @Pattern(regexp = ID) String userId,
            @NotNull @Pattern(regexp = ID) String role,
            @NotNull @Pattern(regexp = ID) String dataSourceId,
            @NotBlank @Size(max = 1_000) String question) {
    }

    record Answer(@NotNull String companyId, @NotBlank @Size(max = 1_000) String answer) {
    }

    private final InvestigationStore investigations;
    private final EvidenceStore evidence;
    private final WorkflowClient temporal;
    private final JsonMapper json;

    InvestigationController(InvestigationStore investigations, EvidenceStore evidence,
            WorkflowClient temporal, JsonMapper json) {
        this.investigations = investigations;
        this.evidence = evidence;
        this.temporal = temporal;
        this.json = json;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String, String> ask(@Valid @RequestBody Question q) {
        String id = UUID.randomUUID().toString();
        Start start = new Start(id, q.companyId(), q.userId(), q.role(), q.dataSourceId(), q.question());
        investigations.create(start);
        InvestigationWorkflow workflow = temporal.newWorkflowStub(InvestigationWorkflow.class,
                WorkflowOptions.newBuilder().setWorkflowId(id)
                        .setTaskQueue(InvestigationWorkflow.TASK_QUEUE).build());
        WorkflowClient.start(workflow::investigate, start);
        return Map.of("id", id);
    }

    @GetMapping("/{id}")
    Map<String, Object> get(@PathVariable UUID id, @RequestParam String companyId) {
        InvestigationStore.Saved saved = find(companyId, id);
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("question", saved.question());
        answer.put("status", saved.status());
        answer.put("askPerson", saved.askPerson());
        answer.put("steps", investigations.steps(companyId, id));
        answer.put("report", saved.report() == null ? null : json.readTree(saved.report()));
        return answer;
    }

    @PostMapping("/{id}/answer")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void answer(@PathVariable UUID id, @Valid @RequestBody Answer answer) {
        if (!find(answer.companyId(), id).status().equals("WAITING_FOR_ANSWER")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "It isn't waiting for an answer.");
        }
        try {
            temporal.newWorkflowStub(InvestigationWorkflow.class, id.toString()).answer(answer.answer());
        } catch (WorkflowNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "It has already ended.");
        }
    }

    /** The query behind a number, with its full result. */
    @GetMapping(path = "/{id}/evidence/{evidenceId}", produces = MediaType.APPLICATION_JSON_VALUE)
    String evidence(@PathVariable UUID id, @PathVariable String evidenceId,
            @RequestParam String companyId) throws IOException {
        find(companyId, id); // the investigation must belong to this company
        if (!evidenceId.matches(ID)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return evidence.read(companyId, id.toString(), evidenceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private InvestigationStore.Saved find(String companyId, UUID id) {
        return investigations.find(companyId, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
