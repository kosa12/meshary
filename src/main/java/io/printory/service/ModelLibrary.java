package io.printory.service;

import io.printory.exception.InvalidModelMetadataException;
import io.printory.exception.InvalidPageException;
import io.printory.exception.ModelNotFoundException;
import io.printory.model.LibraryModel;
import io.printory.model.ModelMetadata;
import io.printory.model.ModelPage;
import io.printory.repository.ModelRepository;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ModelLibrary {

    private final ModelRepository models;
    private final ModelThumbnails thumbnails;

    public ModelPage list(UUID owner, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new InvalidPageException();
        }
        var entries = models.list(owner, (long) page * size, size + 1);
        var cards = entries.stream().limit(size).map(model -> withThumbnail(owner, model)).toList();
        return new ModelPage(cards, entries.size() > size);
    }

    public LibraryModel get(UUID owner, UUID id) {
        return withThumbnail(owner, models.find(owner, id).orElseThrow(ModelNotFoundException::new));
    }

    public LibraryModel create(UUID owner, ModelMetadata input) {
        return models.create(owner, validate(input));
    }

    public LibraryModel update(UUID owner, UUID id, ModelMetadata input) {
        return withThumbnail(owner, models.update(owner, id, validate(input)).orElseThrow(ModelNotFoundException::new));
    }

    public void delete(UUID owner, UUID id) {
        if (!models.delete(owner, id)) {
            throw new ModelNotFoundException();
        }
        thumbnails.removeForDeletedModel(owner, id);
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
