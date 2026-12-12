package io.meshary.service;

import io.meshary.exception.InvalidBulkRequestException;
import io.meshary.exception.LabelNotFoundException;
import io.meshary.exception.MesharyException;
import io.meshary.model.BulkAction;
import io.meshary.model.BulkResult;
import io.meshary.repository.LabelRepository;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Preserves request order and reports failures individually. */
@Slf4j
@Service
public class BulkModels {

    private final ModelLibrary library;
    private final Labels labels;
    private final LabelRepository labelRepository;
    private final int maxModels;

    BulkModels(ModelLibrary library, Labels labels, LabelRepository labelRepository,
            @Value("${meshary.bulk.max-models:100}") int maxModels) {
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
        if (action == BulkAction.FAVORITE || action == BulkAction.UNFAVORITE) {
            try {
                var owned = library.setFavorites(owner, ids, action == BulkAction.FAVORITE);
                return BulkResult.of(ids.stream().map(id -> owned.contains(id)
                        ? new BulkResult.Item(id, true, null)
                        : new BulkResult.Item(id, false, "model_not_found")).toList());
            } catch (org.jooq.exception.DataAccessException failure) {
                log.warn("Bulk favorite transaction failed, retrying individually", failure);
            }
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
        } catch (MesharyException failure) {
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
