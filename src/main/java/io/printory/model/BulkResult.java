package io.printory.model;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One entry per requested model; {@code code} names the problem when {@code ok} is false. */
public record BulkResult(List<Item> results, int succeeded, int failed) {

    public record Item(UUID id, boolean ok, @Nullable String code) {}

    public static BulkResult of(List<Item> items) {
        var succeeded = (int) items.stream().filter(Item::ok).count();
        return new BulkResult(items, succeeded, items.size() - succeeded);
    }
}
