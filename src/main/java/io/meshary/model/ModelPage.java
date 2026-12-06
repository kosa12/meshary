package io.meshary.model;

import java.util.List;

public record ModelPage(List<LibraryModel> items, boolean hasMore) {}
