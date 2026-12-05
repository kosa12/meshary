package io.printory.service;

import io.printory.exception.InvalidModelMetadataException;
import io.printory.model.ModelMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelMetadataValidationTest {

    @Test
    void trimsAttributionAndTreatsBlankOptionalFieldsAsAbsent() {
        var metadata = ModelLibrary.validate(new ModelMetadata(" Gear ", " ", " Maker ",
                " HTTPS://example.invalid/gear ", null));
        assertThat(metadata).isEqualTo(new ModelMetadata("Gear", null, "Maker", "HTTPS://example.invalid/gear", null));
    }

    @Test
    void preservesAnHttpSourceLink() {
        var source = "http://example.invalid/gear?revision=1#parts";
        var metadata = ModelLibrary.validate(new ModelMetadata("Gear", null, null, source, null));
        assertThat(metadata.sourceUrl()).isEqualTo(source);
    }

    @Test
    void rejectsInputsOutsideTheMetadataLimits() {
        assertThatThrownBy(() -> ModelLibrary.validate(new ModelMetadata("T".repeat(121), null, null, null, null)))
                .isInstanceOf(InvalidModelMetadataException.class).hasMessageContaining("Title");
        assertThatThrownBy(() -> ModelLibrary.validate(new ModelMetadata("Gear", "D".repeat(4001), null, null, null)))
                .isInstanceOf(InvalidModelMetadataException.class).hasMessageContaining("Description");
        assertThatThrownBy(() -> ModelLibrary.validate(new ModelMetadata("Gear", null, "Maker\0name", null, null)))
                .isInstanceOf(InvalidModelMetadataException.class).hasMessageContaining("Author");
    }

    @ParameterizedTest
    @ValueSource(strings = {"example.invalid/gear", "ftp://example.invalid/gear", "https://someone@example.invalid/gear",
            "https:example.invalid/gear", "https://example.invalid/bad path"})
    void rejectsSourceLinksThatCannotBeSafelyOpened(String url) {
        assertThatThrownBy(() -> ModelLibrary.validate(new ModelMetadata("Gear", null, null, url, null)))
                .isInstanceOf(InvalidModelMetadataException.class).hasMessageContaining("HTTP or HTTPS");
    }
}
