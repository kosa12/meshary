package io.printory.service;

import io.printory.exception.InvalidBulkRequestException;
import io.printory.exception.LabelNotFoundException;
import io.printory.exception.PrintoryException;
import io.printory.model.BulkAction;
import io.printory.model.BulkResult;
import io.printory.repository.LabelRepository;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Applies one action to several of an owner's models. Each model is handled on its own through the same services
 * as the single-model endpoints, so ownership is checked per model and one failure never undoes the others.
 */
@Slf4j
@Service
public class BulkModels {

    private final ModelLibrary library;
    private final Labels labels;
    private final LabelRepository labelRepository;
    private final int maxModels;

    BulkModels(ModelLibrary library, Labels labels, LabelRepository labelRepository,
            @Value("${printory.bulk.max-models:100}") int maxModels) {
        this.library = library;
        this.labels = labels;
        this.labelRepository = labelRepository;
        this.maxModels = maxModels;
    }

    public BulkResult apply(UUID owner, String actionName, List<String> modelIds, String labelId) {
        var action = BulkAction.parse(actionName);
        var ids = parseIds(modelIds);
        var label = action.labelKind() == null ? null : parseLabel(labelId);
        if (label != null && !labelRepository.exists(owner, action.labelKind(), label)) {
            throw new LabelNotFoundException();
        }
        return BulkResult.of(ids.stream().map(id -> applyTo(owner, action, id, label)).toList());
    }

    private BulkResult.Item applyTo(UUID owner, BulkAction action, UUID id, UUID label) {
        try {
            switch (action) {
                case ADD_COLLECTION, ADD_TAG -> labels.assign(owner, action.labelKind(), id, label);
                case REMOVE_COLLECTION, REMOVE_TAG -> labels.unassign(owner, action.labelKind(), id, label);
                case FAVORITE -> library.setFavorite(owner, id, true);
                case UNFAVORITE -> library.setFavorite(owner, id, false);
                case DELETE -> library.delete(owner, id);
            }
            return new BulkResult.Item(id, true, null);
        } catch (LabelNotFoundException missing) {
            // The label was verified up front, so a miss here means the model is not the caller's.
            return new BulkResult.Item(id, false, "model_not_found");
        } catch (PrintoryException failure) {
            return new BulkResult.Item(id, false, failure.getCode());
        } catch (RuntimeException failure) {
            log.error("Bulk {} failed for model {}", action, id, failure);
            return new BulkResult.Item(id, false, "internal_error");
        }
    }

    private List<UUID> parseIds(List<String> values) {
        if (values == null || values.isEmpty()) {
            throw new InvalidBulkRequestException("Select at least one model.");
        }
        var unique = new LinkedHashSet<UUID>();
        for (var value : values) {
            try {
                unique.add(UUID.fromString(value));
            } catch (IllegalArgumentException invalid) {
                throw new InvalidBulkRequestException("Model identifiers must be valid.");
            }
        }
        if (unique.size() > maxModels) {
            throw new InvalidBulkRequestException("Select at most " + maxModels + " models at a time.");
        }
        return List.copyOf(unique);
    }

    private static UUID parseLabel(String value) {
        try {
            return UUID.fromString(value == null ? "" : value);
        } catch (IllegalArgumentException invalid) {
            throw new InvalidBulkRequestException("Choose a collection or tag for this action.");
        }
    }
}
