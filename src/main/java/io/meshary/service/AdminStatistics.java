package io.meshary.service;

import io.meshary.model.AdminOverview;
import io.meshary.repository.LibraryUsageRepository;
import java.io.IOException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminStatistics {

    private final LibraryUsageRepository usage;
    private final BlobStore blobs;
    private final ObjectProvider<BuildProperties> buildProperties;

    public AdminOverview overview() {
        var library = usage.snapshot();
        var build = buildProperties.getIfAvailable();
        var version = build == null ? null : build.getVersion();
        return new AdminOverview(version == null ? "development" : version, "UP", usableDiskBytes(), blobs.filesDirectory().toString(), library);
    }

    private @Nullable Long usableDiskBytes() {
        try {
            return blobs.usableSpace();
        } catch (IOException failure) {
            log.warn("Could not measure usable storage space ({})", failure.getClass().getName());
            return null;
        }
    }
}
