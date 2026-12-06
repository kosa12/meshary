package io.printory.model;

import io.printory.exception.InvalidFilterException;
import io.printory.model.ModelFilter.Sort;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelFilterParseTest {

    @Test
    void defaultsToRecentlyUpdatedAndToRelevanceWhenSearching() {
        var plain = ModelFilter.parse(null, null, null, null, false, null);
        assertThat(plain.sort()).isEqualTo(Sort.UPDATED);
        assertThat(plain.match()).isNull();
        assertThat(plain.collection()).isNull();
        assertThat(plain.extensions()).isNull();
        assertThat(ModelFilter.parse("gear", "", " ", "", false, " ").sort()).isEqualTo(Sort.RELEVANCE);
    }

    @Test
    void parsesIdsFormatsAndSortsCaseInsensitively() {
        var collection = UUID.randomUUID();
        var tag = UUID.randomUUID();
        var filter = ModelFilter.parse("gear", collection.toString(), tag.toString(), "STEP", true, "Title");
        assertThat(filter.collection()).isEqualTo(collection);
        assertThat(filter.tag()).isEqualTo(tag);
        assertThat(filter.extensions()).isEqualTo(List.of("step", "stp"));
        assertThat(filter.favorite()).isTrue();
        assertThat(filter.sort()).isEqualTo(Sort.TITLE);
        assertThat(ModelFilter.parse(null, null, null, "3MF", false, "CREATED").extensions()).containsExactly("3mf");
        assertThat(ModelFilter.parse(null, null, null, "stl", false, null).extensions()).containsExactly("stl");
        assertThat(ModelFilter.parse(null, null, null, "obj", false, null).extensions()).containsExactly("obj");
        assertThat(ModelFilter.parse("x", null, null, null, false, "relevance").sort()).isEqualTo(Sort.RELEVANCE);
    }

    @Test
    void rejectsInvalidValues() {
        assertThatThrownBy(() -> ModelFilter.parse(null, null, null, null, false, "random")).isInstanceOf(InvalidFilterException.class);
        assertThatThrownBy(() -> ModelFilter.parse(null, null, null, null, false, "relevance")).isInstanceOf(InvalidFilterException.class);
        assertThatThrownBy(() -> ModelFilter.parse("   ", null, null, null, false, "relevance")).isInstanceOf(InvalidFilterException.class);
        assertThatThrownBy(() -> ModelFilter.parse(null, null, null, "exe", false, null)).isInstanceOf(InvalidFilterException.class);
        assertThatThrownBy(() -> ModelFilter.parse(null, null, null, "st l", false, null)).isInstanceOf(InvalidFilterException.class);
        assertThatThrownBy(() -> ModelFilter.parse(null, "1", null, null, false, null)).isInstanceOf(InvalidFilterException.class);
        assertThatThrownBy(() -> ModelFilter.parse(null, null, "not-a-uuid", null, false, null)).isInstanceOf(InvalidFilterException.class);
    }

    @Test
    void textWithoutWordsStillCountsAsASearch() {
        var filter = ModelFilter.parse("!!!", null, null, null, false, null);
        assertThat(filter.match()).isEmpty();
        assertThat(filter.sort()).isEqualTo(Sort.RELEVANCE);
    }
}
