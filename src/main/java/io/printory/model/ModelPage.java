package io.printory.model;

import java.util.List;

public record ModelPage(List<LibraryModel> items, boolean hasMore) {}
