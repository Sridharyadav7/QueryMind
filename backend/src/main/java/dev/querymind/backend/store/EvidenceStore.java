package dev.querymind.backend.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.regex.Pattern;

import dev.querymind.backend.BackendProperties;
import org.springframework.stereotype.Component;

/** Keeps the full result behind every number, as one file per query, apart for each company. */
@Component
public class EvidenceStore {

    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9_@-][A-Za-z0-9._@-]{0,99}");

    private final Path root;

    public EvidenceStore(BackendProperties properties) {
        this.root = properties.evidence();
    }

    /** Saving the same evidence again replaces it, so a repeated step does no harm. */
    public void save(String companyId, String investigationId, String evidenceId, String json)
            throws IOException {
        Path file = file(companyId, investigationId, evidenceId);
        Files.createDirectories(file.getParent());
        Path unfinished = Files.createTempFile(file.getParent(), evidenceId, ".tmp");
        Files.writeString(unfinished, json);
        Files.move(unfinished, file, StandardCopyOption.REPLACE_EXISTING);
    }

    public Optional<String> read(String companyId, String investigationId, String evidenceId)
            throws IOException {
        try {
            return Optional.of(Files.readString(file(companyId, investigationId, evidenceId)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
    }

    private Path file(String... names) {
        for (String name : names) {
            if (!SAFE_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("Not a valid name.");
            }
        }
        return root.resolve(names[0]).resolve(names[1]).resolve(names[2] + ".json");
    }
}
