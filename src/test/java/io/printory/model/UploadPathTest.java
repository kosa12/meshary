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

    @Test
    void classifiesEverySupportedExtensionCaseInsensitively() {
        var expected = java.util.Map.ofEntries(java.util.Map.entry("a.stl", "MESH"), java.util.Map.entry("a.OBJ", "MESH"),
                java.util.Map.entry("a.step", "CAD"), java.util.Map.entry("a.stp", "CAD"), java.util.Map.entry("a.3MF", "PROJECT"),
                java.util.Map.entry("a.pdf", "DOCUMENT"), java.util.Map.entry("a.txt", "DOCUMENT"), java.util.Map.entry("a.md", "DOCUMENT"),
                java.util.Map.entry("a.png", "IMAGE"), java.util.Map.entry("a.JPG", "IMAGE"), java.util.Map.entry("a.jpeg", "IMAGE"),
                java.util.Map.entry("a.webp", "IMAGE"));
        expected.forEach((path, kind) -> assertThat(UploadPath.parse(path).kind()).as(path).isEqualTo(kind));
    }

    @Test
    void enforcesLengthLimitsOnTheWholePathAndEachSegment() {
        assertThat(UploadPath.parse("a".repeat(251) + ".stl").path()).hasSize(255);
        assertThatThrownBy(() -> UploadPath.parse("a".repeat(252) + ".stl")).isInstanceOf(InvalidUploadException.class);
        assertThatThrownBy(() -> UploadPath.parse(null)).isInstanceOf(InvalidUploadException.class);
        assertThatThrownBy(() -> UploadPath.parse("a".repeat(3073))).isInstanceOf(InvalidUploadException.class);
        var folders = ("d".repeat(100) + "/").repeat(11);
        assertThatThrownBy(() -> UploadPath.parse(folders + "a.stl")).isInstanceOf(InvalidUploadException.class);
        assertThat(UploadPath.parse(("d".repeat(100) + "/").repeat(9) + "a.stl").path().getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .hasSizeLessThanOrEqualTo(1024);
    }

    @ParameterizedTest
    @ValueSource(strings = {"folder./a.stl", "%20folder/a.stl", "folder%20/a.stl", "a.stl%20", "a.stl.", "a%3Fb.stl", "a%2Ab.stl",
            "a%22b.stl", "a%3Cb.stl", "a%7Cb.stl", "a%E2%80%8Eb.stl", "%20/a.stl", "a.stl/"})
    void rejectsPathsWithUnsafeSegmentsOrCharacters(String path) {
        assertThatThrownBy(() -> UploadPath.parse(path)).isInstanceOf(InvalidUploadException.class);
    }
}
