package io.meshary.service;

import io.meshary.exception.InvalidModelMetadataException;
import io.meshary.exception.InvalidPageException;
import io.meshary.exception.ModelNotFoundException;
import io.meshary.model.LibraryModel;
import io.meshary.model.ModelFilter;
import io.meshary.model.ModelMetadata;
import io.meshary.model.ModelPage;
import io.meshary.repository.LabelRepository;
import io.meshary.repository.ModelRepository;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class ModelLibrary {

    private static final java.util.regex.Pattern IMPORT_KEY = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final ModelRepository models;
    private final ModelThumbnails thumbnails;
    private final LabelRepository labels;

    public ModelPage list(UUID owner, int page, int size, ModelFilter filter) {
        if (page < 0 || size < 1 || size > 50) {
            throw new InvalidPageException();
        }
        List<LibraryModel> entries = List.of();
        if (filter.match() == null || !filter.match().isEmpty()) {
            var ids = models.ids(owner, filter, (long) page * size, size + 1);
            var byId = models.findAll(owner, ids).stream().collect(Collectors.toMap(LibraryModel::id, model -> model));
            entries = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
        }
        var visible = entries.stream().limit(size).toList();
        var visibleIds = visible.stream().map(LibraryModel::id).toList();
        var memberships = labels.memberships(owner, visibleIds);
        var favorites = models.favorites(owner, visibleIds);
        boolean hasThumbnails = thumbnails.hasDirectory(owner);
        var cards = visible.stream().map(model -> {
            var card = withLabels(model, memberships).withFavorite(favorites.contains(model.id()));
            return hasThumbnails ? withThumbnail(owner, card) : card;
        }).toList();
        return new ModelPage(cards, entries.size() > size);
    }

    java.util.Set<UUID> setFavorites(UUID owner, List<UUID> ids, boolean favorite) {
        return models.setFavorites(owner, ids, favorite);
    }

    public void setFavorite(UUID owner, UUID id, boolean favorite) {
        if (setFavorites(owner, List.of(id), favorite).isEmpty()) {
            throw new ModelNotFoundException();
        }
    }

    public LibraryModel get(UUID owner, UUID id) {
        return decorate(owner, models.find(owner, id).orElseThrow(ModelNotFoundException::new));
    }

    public LibraryModel create(UUID owner, ModelMetadata input) {
        return create(owner, input, null).model();
    }

    /** Creates the model, or returns the one this import key created earlier (the flag is false then). */
    public ModelRepository.Created create(UUID owner, ModelMetadata input, String importKey) {
        var key = importKey == null || importKey.isBlank() ? null : importKey.strip();
        if (key != null && !IMPORT_KEY.matcher(key).matches()) {
            throw new InvalidModelMetadataException("The import key must be 1 to 64 letters, digits, hyphens or underscores.");
        }
        var created = models.create(owner, validate(input), key);
        if (created.isNew()) {
            // The title is user text and may contain line breaks, so only identifiers are logged.
            log.info("Model created: model={} owner={} imported={}", created.model().id(), owner, key != null);
        }
        return created;
    }

    public LibraryModel update(UUID owner, UUID id, ModelMetadata input) {
        return decorate(owner, models.update(owner, id, validate(input)).orElseThrow(ModelNotFoundException::new));
    }

    public void delete(UUID owner, UUID id) {
        if (!models.delete(owner, id)) {
            throw new ModelNotFoundException();
        }
        thumbnails.removeForDeletedModel(owner, id);
    }

    private LibraryModel decorate(UUID owner, LibraryModel model) {
        return withThumbnail(owner, withLabels(model, labels.memberships(owner, List.of(model.id())))
                .withFavorite(models.favorites(owner, List.of(model.id())).contains(model.id())));
    }

    private static LibraryModel withLabels(LibraryModel model, java.util.Map<UUID, LabelRepository.Memberships> memberships) {
        var found = memberships.get(model.id());
        return found == null ? model : model.withLabels(found.collections(), found.tags());
    }

    private LibraryModel withThumbnail(UUID owner, LibraryModel model) {
        var version = thumbnails.updatedAt(owner, model.id());
        return version == null ? model : model.withThumbnail(version);
    }

    static ModelMetadata validate(ModelMetadata input) {
        var title = clean(input.title(), 120, "Title");
        if (title == null) {
            throw new InvalidModelMetadataException("Enter a model title.");
        }
        var source = clean(input.sourceUrl(), 2048, "Source URL");
        if (source != null) {
            validateSourceUrl(source);
        }
        return new ModelMetadata(title, clean(input.description(), 4000, "Description"),
                clean(input.author(), 120, "Author"), source, clean(input.license(), 120, "License"));
    }

    private static String clean(String value, int limit, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        var trimmed = value.strip();
        if (trimmed.length() > limit || trimmed.indexOf('\0') >= 0) {
            throw new InvalidModelMetadataException(field + " must be valid text of at most " + limit + " characters.");
        }
        return trimmed;
    }

    private static void validateSourceUrl(String source) {
        var error = "Use an absolute HTTP or HTTPS source URL without credentials.";
        try {
            var uri = new URI(source);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new InvalidModelMetadataException(error);
            }
        } catch (URISyntaxException ignored) {
            throw new InvalidModelMetadataException(error);
        }
    }
}
