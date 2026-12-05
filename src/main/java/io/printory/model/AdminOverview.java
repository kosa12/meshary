package io.printory.model;

import org.jspecify.annotations.Nullable;

public record AdminOverview(String version, String databaseStatus, @Nullable Long usableDiskBytes, LibraryUsage library) {

    public record LibraryUsage(int accounts, int models, int files, long logicalBytes, long storedOriginalBytes,
                               int unavailableOriginals) {}
}
