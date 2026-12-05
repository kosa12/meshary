package io.printory.service;

import io.printory.exception.LabelLimitException;
import io.printory.exception.LabelNotFoundException;
import io.printory.exception.ModelNotFoundException;
import io.printory.model.LabelKind;
import io.printory.model.LabelName;
import io.printory.model.LabelSummary;
import io.printory.repository.LabelRepository;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class Labels {

    private final LabelRepository labels;
    private final int maxPerKind;

    Labels(LabelRepository labels, @Value("${printory.labels.max-per-kind:500}") int maxPerKind) {
        this.labels = labels;
        this.maxPerKind = maxPerKind;
    }

    public List<LabelSummary> list(UUID owner, LabelKind kind) {
        return labels.list(owner, kind);
    }

    public LabelSummary create(UUID owner, LabelKind kind, String name) {
        var parsed = LabelName.parse(name, kind);
        if (labels.countOf(owner, kind) >= maxPerKind) {
            throw new LabelLimitException(kind, maxPerKind);
        }
        return labels.create(owner, kind, parsed);
    }

    public LabelSummary rename(UUID owner, LabelKind kind, UUID id, String name) {
        return labels.rename(owner, kind, id, LabelName.parse(name, kind)).orElseThrow(LabelNotFoundException::new);
    }

    public void delete(UUID owner, LabelKind kind, UUID id) {
        if (!labels.delete(owner, kind, id)) {
            throw new LabelNotFoundException();
        }
    }

    public void assign(UUID owner, LabelKind kind, UUID model, UUID label) {
        if (labels.assign(owner, kind, model, label) == LabelRepository.Assignment.NOT_FOUND) {
            throw new LabelNotFoundException();
        }
    }

    public void unassign(UUID owner, LabelKind kind, UUID model, UUID label) {
        if (!labels.unassign(owner, kind, model, label)) {
            throw new LabelNotFoundException();
        }
    }
}
