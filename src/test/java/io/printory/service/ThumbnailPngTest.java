package io.printory.service;

import io.printory.exception.InvalidThumbnailException;
import io.printory.exception.ThumbnailTooLargeException;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ThumbnailPngTest {

    @Test
    void preservesPixelsAndDiscardsAncillaryChunks() throws Exception {
        var source = png(2, 1);
        var comment = "Comment\0thumbnail test metadata".getBytes(ISO_8859_1);
        var chunk = ByteBuffer.allocate(comment.length + 12).putInt(comment.length).putInt(0x74455874).put(comment);
        var crc = new CRC32();
        crc.update(chunk.array(), 4, comment.length + 4);
        chunk.putInt((int) crc.getValue());
        var withMetadata = new ByteArrayOutputStream();
        withMetadata.write(source, 0, 33);
        withMetadata.writeBytes(chunk.array());
        withMetadata.write(source, 33, source.length - 33);

        var result = ThumbnailPng.canonicalize(new ByteArrayInputStream(withMetadata.toByteArray()));
        assertThat(new String(result, ISO_8859_1)).doesNotContain("thumbnail test metadata");
        var decoded = ImageIO.read(new ByteArrayInputStream(result));
        assertThat(decoded.getWidth()).isEqualTo(2);
        assertThat(decoded.getRGB(0, 0)).isEqualTo(0xff32aaff);
    }

    @Test
    void rejectsOversizeInputAndExcessiveDimensions() throws Exception {
        assertThatThrownBy(() -> ThumbnailPng.canonicalize(new ByteArrayInputStream(new byte[ThumbnailPng.MAX_BYTES + 1])))
                .isInstanceOf(ThumbnailTooLargeException.class);
        var tooWide = png(513, 1);
        assertThatThrownBy(() -> ThumbnailPng.canonicalize(new ByteArrayInputStream(tooWide)))
                .isInstanceOf(InvalidThumbnailException.class).hasMessageContaining("512 × 512");
    }

    @Test
    void preservesPaletteColorsAndTransparency() throws Exception {
        var colors = new IndexColorModel(8, 2, new int[]{0xffff8800, 0x00112233}, 0, true, 1,
                java.awt.image.DataBuffer.TYPE_BYTE);
        var source = new BufferedImage(2, 1, BufferedImage.TYPE_BYTE_INDEXED, colors);
        source.getRaster().setSample(1, 0, 0, 1);
        var output = new ByteArrayOutputStream();
        assertThat(ImageIO.write(source, "png", output)).isTrue();

        var result = ThumbnailPng.canonicalize(new ByteArrayInputStream(output.toByteArray()));
        var decoded = ImageIO.read(new ByteArrayInputStream(result));
        assertThat(decoded.getRGB(0, 0)).isEqualTo(0xffff8800);
        assertThat(decoded.getRGB(1, 0) >>> 24).isZero();
    }

    @Test
    void rejectsForgedChunkLengthsCorruptCrcAndTrailingData() throws Exception {
        var source = png(1, 1);
        var forged = source.clone();
        ByteBuffer.wrap(forged).putInt(33, Integer.MAX_VALUE);
        assertThatThrownBy(() -> ThumbnailPng.canonicalize(new ByteArrayInputStream(forged)))
                .isInstanceOf(InvalidThumbnailException.class);

        var corrupt = source.clone();
        corrupt[32] ^= 1;
        assertThatThrownBy(() -> ThumbnailPng.canonicalize(new ByteArrayInputStream(corrupt)))
                .isInstanceOf(InvalidThumbnailException.class);

        var trailing = Arrays.copyOf(source, source.length + 1);
        assertThatThrownBy(() -> ThumbnailPng.canonicalize(new ByteArrayInputStream(trailing)))
                .isInstanceOf(InvalidThumbnailException.class);
    }

    @Test
    void rejectsStructurallyInvalidPngs() throws Exception {
        var valid = png(1, 1);
        var header = Arrays.copyOf(valid, 33);
        var rest = Arrays.copyOfRange(valid, 33, valid.length);
        var wrongSignature = valid.clone();
        wrongSignature[1] = 'X';
        var firstChunkNotHeader = valid.clone();
        System.arraycopy("IDAT".getBytes(ISO_8859_1), 0, firstChunkNotHeader, 12, 4);
        var shortHeader = valid.clone();
        ByteBuffer.wrap(shortHeader).putInt(8, 12);
        var emptyImage = valid.clone();
        ByteBuffer.wrap(emptyImage).putInt(16, 0);

        var cases = new byte[][]{
                Arrays.copyOf(valid, 4), wrongSignature, firstChunkNotHeader, shortHeader, emptyImage,
                concat(header, Arrays.copyOfRange(header, 8, 33), rest),
                concat(header, chunk("ABCD", new byte[0]), rest),
                concat(header, chunk("IEND", new byte[0])),
                concat(header, chunk("IDAT", new byte[]{1, 2, 3, 4}), chunk("IEND", new byte[0])),
        };
        for (var invalid : cases) {
            assertThatThrownBy(() -> ThumbnailPng.canonicalize(new ByteArrayInputStream(invalid)))
                    .isInstanceOf(InvalidThumbnailException.class);
        }
    }

    private static byte[] chunk(String type, byte[] data) {
        var chunk = ByteBuffer.allocate(data.length + 12).putInt(data.length).put(type.getBytes(ISO_8859_1)).put(data);
        var crc = new CRC32();
        crc.update(chunk.array(), 4, data.length + 4);
        return chunk.putInt((int) crc.getValue()).array();
    }

    private static byte[] concat(byte[]... parts) {
        var output = new ByteArrayOutputStream();
        for (var part : parts) {
            output.writeBytes(part);
        }
        return output.toByteArray();
    }

    private static byte[] png(int width, int height) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xff32aaff);
        var output = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "png", output)).isTrue();
        return output.toByteArray();
    }
}
