package io.meshary.service;

import io.meshary.exception.ModelNotFoundException;
import io.meshary.exception.ThumbnailNotFoundException;
import io.meshary.exception.ThumbnailStorageException;
import io.meshary.exception.UploadBusyException;
import io.meshary.repository.ModelRepository;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.stream.IntStream;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.stereotype.Service;

import static io.meshary.service.ManagedStorage.attributes;
import static io.meshary.service.ManagedStorage.requireDirectory;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

@Service
@DependsOnDatabaseInitialization
@Slf4j
public class ModelThumbnails implements InitializingBean {

    private final ModelRepository models;
    private final Path dataDirectory;
    private final Semaphore uploads = new Semaphore(2);
    private final Object[] locks = IntStream.range(0, 32).mapToObj(_ -> new Object()).toArray();
    private Path root;

    ModelThumbnails(ModelRepository models, @Value("${meshary.data-dir}") String dataDirectory) {
        this.models = models;
        this.dataDirectory = Path.of(dataDirectory);
    }

    @Override
    public void afterPropertiesSet() throws IOException {
        root = dataDirectory.toRealPath().resolve("thumbnails");
    }

    public long save(UUID owner, UUID model, InputStream input) {
        return save(owner, model, input, false).updatedAt();
    }

    public record Saved(long updatedAt, boolean written) {}

    /**
     * Stores the image. With {@code onlyIfMissing} an existing thumbnail is kept and reported unchanged, decided under
     * the same lock as the write, so an automatic thumbnail can never replace one a user chose in the meantime.
     */
    public Saved save(UUID owner, UUID model, InputStream input, boolean onlyIfMissing) {
        requireModel(owner, model);
        if (!uploads.tryAcquire()) {
            throw new UploadBusyException();
        }
        try {
            var png = ThumbnailPng.canonicalize(input);
            synchronized (lock(model)) {
                requireModel(owner, model);
                var target = path(owner, model);
                requireDirectory(root, true);
                requireDirectory(target.getParent(), true);
                if (onlyIfMissing) {
                    var current = attributes(target);
                    if (current != null && current.isRegularFile()) {
                        return new Saved(current.lastModifiedTime().toMillis(), false);
                    }
                }
                var pending = pending(target);
                Files.deleteIfExists(pending);
                try {
                    Files.write(pending, png, WRITE, CREATE_NEW, NOFOLLOW_LINKS);
                    var version = Files.getLastModifiedTime(pending, NOFOLLOW_LINKS).toMillis();
                    Files.move(pending, target, ATOMIC_MOVE, REPLACE_EXISTING);
                    return new Saved(version, true);
                } finally {
                    deleteFile(pending);
                }
            }
        } catch (IOException failure) {
            throw new ThumbnailStorageException(failure);
        } finally {
            uploads.release();
        }
    }

    public byte[] read(UUID owner, UUID model) {
        requireModel(owner, model);
        var target = path(owner, model);
        try {
            requireDirectory(root, false);
            requireDirectory(target.getParent(), false);
            var file = attributes(target);
            if (file == null || !file.isRegularFile() || file.size() > ThumbnailPng.MAX_BYTES) {
                throw new ThumbnailNotFoundException();
            }
            try (var input = Files.newInputStream(target, READ, NOFOLLOW_LINKS)) {
                var png = input.readNBytes(ThumbnailPng.MAX_BYTES + 1);
                if (png.length == 0 || png.length > ThumbnailPng.MAX_BYTES) {
                    throw new ThumbnailNotFoundException();
                }
                return png;
            }
        } catch (NoSuchFileException missing) {
            throw new ThumbnailNotFoundException();
        } catch (IOException failure) {
            throw new ThumbnailStorageException(failure);
        }
    }

    boolean hasDirectory(UUID owner) {
        return Files.isDirectory(root, NOFOLLOW_LINKS) && Files.isDirectory(root.resolve(owner.toString()), NOFOLLOW_LINKS);
    }

    // Called with model IDs already scoped to the owner by the library repository.
    @Nullable Long updatedAt(UUID owner, UUID model) {
        var target = path(owner, model);
        try {
            requireDirectory(root, false);
            requireDirectory(target.getParent(), false);
            var file = attributes(target);
            return file != null && file.isRegularFile() ? file.lastModifiedTime().toMillis() : null;
        } catch (IOException unavailable) {
            return null;
        }
    }

    void removeForDeletedModel(UUID owner, UUID model) {
        synchronized (lock(model)) {
            var target = path(owner, model);
            try {
                requireDirectory(root, false);
                requireDirectory(target.getParent(), false);
                deleteFile(target);
                deleteFile(pending(target));
            } catch (NoSuchFileException missing) {
                return;
            } catch (IOException failure) {
                log.warn("Could not access a thumbnail directory during cleanup ({})", failure.getClass().getName());
            }
        }
    }

    private void requireModel(UUID owner, UUID model) {
        if (!models.exists(owner, model)) {
            throw new ModelNotFoundException();
        }
    }

    private Path path(UUID owner, UUID model) {
        return root.resolve(owner.toString()).resolve(model + ".png");
    }

    private Object lock(UUID model) {
        return locks[Math.floorMod(model.hashCode(), locks.length)];
    }

    private static Path pending(Path target) {
        return target.resolveSibling(target.getFileName() + ".pending");
    }

    private static void deleteFile(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException failure) {
            log.warn("Could not clean up a thumbnail file ({})", failure.getClass().getName());
        }
    }
}
