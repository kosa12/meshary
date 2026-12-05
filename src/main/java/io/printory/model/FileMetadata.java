package io.printory.model;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** Geometry details measured by the owner's browser. Advisory only; the server checks ranges, not correctness. */
public record FileMetadata(String status, int parserVersion, @Nullable List<Double> dimensions, @Nullable String unit,
                           @Nullable Integer triangles, @Nullable Integer objects, @Nullable String error,
                           long updatedAt) {}
