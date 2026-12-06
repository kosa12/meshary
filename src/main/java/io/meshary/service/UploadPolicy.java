package io.meshary.service;

import io.meshary.exception.FileTypeDisabledException;
import io.meshary.exception.InvalidUploadSettingsException;
import io.meshary.model.UploadPath;
import io.meshary.model.UploadSettings;
import io.meshary.repository.SettingsRepository;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** The file size limit and permitted formats an administrator chose, bounded by what the deployment allows. */
@Slf4j
@Service
public class UploadPolicy {

    private static final String MAX_BYTES = "upload.max_file_bytes";
    private static final String FORMATS = "upload.permitted_extensions";

    private final SettingsRepository settings;
    private final long ceilingBytes;

    public UploadPolicy(SettingsRepository settings, @Value("${meshary.storage.max-blob-bytes}") long ceilingBytes) {
        this.settings = settings;
        this.ceilingBytes = ceilingBytes;
    }

    public long maxFileBytes() {
        return settings.find(MAX_BYTES).map(value -> Math.min(Long.parseLong(value), ceilingBytes)).orElse(ceilingBytes);
    }

    public void requirePermitted(UploadPath path) {
        if (!permittedExtensions().contains(path.extension())) {
            throw new FileTypeDisabledException();
        }
    }

    public UploadSettings current() {
        var permitted = permittedExtensions();
        var formats = UploadPath.EXTENSIONS.entrySet().stream()
                .map(entry -> new UploadSettings.Format(entry.getKey(), entry.getValue(), permitted.contains(entry.getKey()))).toList();
        return new UploadSettings(maxFileBytes(), ceilingBytes, settings.find(MAX_BYTES).isPresent(), formats);
    }

    /** A null size restores the deployment default. */
    public UploadSettings update(UUID actor, @Nullable Long maxFileBytes, Collection<String> permitted) {
        var chosen = new LinkedHashSet<String>();
        for (var extension : permitted) {
            if (!UploadPath.EXTENSIONS.containsKey(extension)) {
                throw new InvalidUploadSettingsException("Unknown file type.");
            }
            chosen.add(extension);
        }
        if (chosen.isEmpty()) {
            throw new InvalidUploadSettingsException("Allow at least one file type.");
        }
        if (maxFileBytes != null && (maxFileBytes < 1 || maxFileBytes > ceilingBytes)) {
            throw new InvalidUploadSettingsException("The file size limit must be between 1 byte and " + ceilingBytes
                    + " bytes, the most this deployment allows.");
        }
        if (maxFileBytes == null) {
            settings.delete(MAX_BYTES);
        } else {
            settings.put(MAX_BYTES, Long.toString(maxFileBytes));
        }
        settings.put(FORMATS, String.join(",", chosen));
        log.info("Upload settings changed: maxFileBytes={} types={} actor={}", maxFileBytes == null ? "default" : maxFileBytes,
                chosen.size(), actor);
        return current();
    }

    private Set<String> permittedExtensions() {
        return settings.find(FORMATS).<Set<String>>map(value -> new LinkedHashSet<>(Arrays.asList(value.split(","))))
                .orElseGet(() -> UploadPath.EXTENSIONS.keySet());
    }
}
