package io.meshary.service;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class ManagedStorage {

    private ManagedStorage() {}

    static void requireDirectory(Path path, boolean create) throws IOException {
        if (create) {
            if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
                return;
            }
            try {
                Files.createDirectory(path);
            } catch (FileAlreadyExistsException ignored) {
                // Validate an existing path without following a symbolic link.
            }
        }
        if (!Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS).isDirectory()) {
            throw new IOException("A managed storage directory is invalid");
        }
    }

    static BasicFileAttributes attributes(Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            return null;
        }
    }
}
