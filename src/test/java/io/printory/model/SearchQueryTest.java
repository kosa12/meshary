package io.printory.model;

import io.printory.exception.InvalidSearchException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SearchQueryTest {

    @Test
    void returnsNullWhenThereIsNothingToSearchFor() {
        assertThat(SearchQuery.parse(null)).isNull();
        assertThat(SearchQuery.parse("")).isNull();
        assertThat(SearchQuery.parse(" \t ")).isNull();
    }

    @Test
    void quotesEachWordAsAPrefixTermAndDropsEverythingElse() {
        assertThat(SearchQuery.parse("gear box")).isEqualTo("\"gear\"* \"box\"*");
        assertThat(SearchQuery.parse("title:robot AND (arm)")).isEqualTo("\"title\"* \"robot\"* \"AND\"* \"arm\"*");
        assertThat(SearchQuery.parse("a\"b'c;d-e*f^g")).isEqualTo("\"a\"* \"b\"* \"c\"* \"d\"* \"e\"* \"f\"* \"g\"*");
        assertThat(SearchQuery.parse("Café ünï 3mf")).isEqualTo("\"Café\"* \"ünï\"* \"3mf\"*");
        assertThat(SearchQuery.parse("日本語 モデル")).isEqualTo("\"日本語\"* \"モデル\"*");
    }

    @Test
    void returnsAnEmptyQueryWhenTheTextHoldsNoWords() {
        assertThat(SearchQuery.parse("!!! ??? ---")).isEmpty();
        assertThat(SearchQuery.parse("\"")).isEmpty();
    }

    @Test
    void boundsTermCountWordLengthAndTextLength() {
        assertThat(SearchQuery.parse("w ".repeat(30)).split(" ")).hasSize(10);
        assertThat(SearchQuery.parse("x".repeat(200))).isEqualTo("\"" + "x".repeat(64) + "\"*");
        assertThat(SearchQuery.parse("x".repeat(200))).isNotNull();
        assertThatThrownBy(() -> SearchQuery.parse("x".repeat(201))).isInstanceOf(InvalidSearchException.class);
    }
}
