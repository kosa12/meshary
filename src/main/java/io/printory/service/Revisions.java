package io.printory.service;

import io.printory.exception.InvalidModelMetadataException;
import io.printory.model.NewDraft;
import io.printory.model.PublishedRevision;
import io.printory.model.RevisionSummary;
import io.printory.exception.ModelNotFoundException;
import io.printory.exception.RevisionNotFoundException;
import io.printory.repository.ModelRepository;
import java.util.List;
import io.printory.repository.RevisionRepository;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class Revisions {

    static final int MAX_CHANGELOG = 1000;
    private final RevisionRepository revisions;
    private final ModelRepository models;

    public PublishedRevision publish(UUID owner, UUID model, UUID draft, String changelog) {
        var note = changelog == null || changelog.isBlank() ? null : changelog.strip();
        if (note != null && (note.length() > MAX_CHANGELOG || note.codePoints().anyMatch(c -> Character.isISOControl(c)
                && c != '\n' && c != '\r' && c != '\t'))) {
            throw new InvalidModelMetadataException("The changelog must be at most " + MAX_CHANGELOG + " characters of plain text.");
        }
        var published = revisions.publish(owner, model, draft, note);
        log.info("Revision published: model={} revision={} sequence={} files={} owner={}", model, published.id(),
                published.sequence(), published.fileCount(), owner);
        return published;
    }

    public NewDraft startDraft(UUID owner, UUID model, UUID from) {
        var draft = revisions.createDraft(owner, model, from);
        log.info("Draft started: model={} draft={} base={} files={} owner={}", model, draft.id(), draft.baseRevisionId(),
                draft.fileCount(), owner);
        return draft;
    }

    public List<RevisionSummary> list(UUID owner, UUID model) {
        if (!models.exists(owner, model)) {
            throw new ModelNotFoundException();
        }
        return revisions.list(owner, model);
    }

    public void makeCurrent(UUID owner, UUID model, UUID revision) {
        if (!models.exists(owner, model)) {
            throw new ModelNotFoundException();
        }
        if (!revisions.makeCurrent(owner, model, revision)) {
            throw new RevisionNotFoundException();
        }
        log.info("Current revision changed: model={} revision={} owner={}", model, revision, owner);
    }
}
