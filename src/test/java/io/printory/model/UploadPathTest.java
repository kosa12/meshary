package io.printory.model;

import io.printory.exception.InvalidUploadException;
import io.printory.exception.UnsupportedFileTypeException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UploadPathTest {

    @Test
    void preservesEncodedUnicodeAndPlusInFolderPaths() {
        assertThat(UploadPath.parse("assembly%2F%C3%BC%2Bgear.STEP"))
                .isEqualTo(new UploadPath("assembly/ü+gear.STEP", "CAD"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "../gear.stl", "folder%2F..%2Fgear.stl", "%2Fgear.stl", "C%3A/gear.stl",
            "folder%5Cgear.stl", "folder//gear.stl", "folder%00/gear.stl", "folder%0d%0a/gear.stl", "x%ZZ.stl"})
    void rejectsUnsafeRelativePaths(String path) {
        assertThatThrownBy(() -> UploadPath.parse(path)).isInstanceOf(InvalidUploadException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"part", "part.exe", "part.gcode", "photo.svg", ".stl"})
    void rejectsUnsupportedFiles(String path) {
        assertThatThrownBy(() -> UploadPath.parse(path)).isInstanceOf(UnsupportedFileTypeException.class);
    }
}
