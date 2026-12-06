package io.meshary.service;

import java.time.Duration;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Frees the disk space of stored files that no draft or revision refers to any more. */
@Slf4j
@Service
@RequiredArgsConstructor
public class StorageCleanup {

    /** A file received or reused more recently than this is never removed, so an upload in flight cannot lose its file. */
    static final Duration GRACE = Duration.ofHours(1);

    private final BlobStore blobs;

    public BlobStore.CleanupResult run(UUID actor) {
        var result = run(System.currentTimeMillis() - GRACE.toMillis());
        log.info("Storage cleanup by administrator: files={} bytes={} failures={} actor={}", result.files(), result.bytes(),
                result.failures(), actor);
        return result;
    }

    /** Daily, a little after startup so that a restart never waits for it. */
    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT24H")
    void scheduled() {
        var result = run(System.currentTimeMillis() - GRACE.toMillis());
        if (result.files() > 0 || result.failures() > 0) {
            log.info("Scheduled storage cleanup: files={} bytes={} failures={}", result.files(), result.bytes(), result.failures());
        }
    }

    /** {@code cutoff} is the latest "last used" time (epoch milliseconds) a file may have to be removed. */
    BlobStore.CleanupResult run(long cutoff) {
        return blobs.cleanUp(cutoff);
    }
}
