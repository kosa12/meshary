package io.printory.model;

import io.printory.exception.InvalidLabelNameException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LabelNameTest {

    @Test
    void trimsCollapsesWhitespaceAndFoldsCaseAndCompatibilityForms() {
        var name = LabelName.parse("  Robots \t\n &   Bots ", LabelKind.TAG);
        assertThat(name.display()).isEqualTo("Robots & Bots");
        assertThat(name.key()).isEqualTo("robots & bots");
        assertThat(LabelName.parse("ＲＯＢＯＴ", LabelKind.TAG).key()).isEqualTo("robot");
        assertThat(LabelName.parse("\u3000Robots\u00a0\u00a0&\u2003Bots\u00a0", LabelKind.TAG).key()).isEqualTo(name.key());
        assertThat(LabelName.parse("ﬁnal", LabelKind.TAG).key()).isEqualTo("final");
        assertThat(LabelName.parse("İstanbul", LabelKind.TAG).key()).isEqualTo(LabelName.parse("İstanbul", LabelKind.TAG).key());
    }

    @Test
    void countsCodePointsNotUtf16Units() {
        assertThat(LabelName.parse("😀".repeat(50), LabelKind.COLLECTION).display()).hasSize(100);
        assertThatThrownBy(() -> LabelName.parse("😀".repeat(51), LabelKind.COLLECTION)).isInstanceOf(InvalidLabelNameException.class);
        assertThat(LabelName.parse("x".repeat(50), LabelKind.TAG).display()).hasSize(50);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "\t\n", "a\u0000b", "a\u0007b", "a‎b", "a‮b", "\ud800"})
    void rejectsEmptyControlFormatAndSurrogateCharacters(String input) {
        assertThatThrownBy(() -> LabelName.parse(input, LabelKind.TAG)).isInstanceOf(InvalidLabelNameException.class)
                .hasMessageContaining("tag");
    }

    @Test
    void namesTheKindInTheErrorMessage() {
        assertThatThrownBy(() -> LabelName.parse("", LabelKind.COLLECTION)).hasMessageContaining("collection");
    }
}
