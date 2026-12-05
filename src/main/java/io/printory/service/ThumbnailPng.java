package io.printory.service;

import ar.com.hjg.pngj.PngReader;
import ar.com.hjg.pngj.PngWriter;
import ar.com.hjg.pngj.chunks.ChunkCopyBehaviour;
import io.printory.exception.InvalidThumbnailException;
import io.printory.exception.ThumbnailTooLargeException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.CRC32;

final class ThumbnailPng {

    static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_EDGE = 512;
    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
    private static final int IHDR = 0x49484452;
    private static final int PLTE = 0x504c5445;
    private static final int IDAT = 0x49444154;
    private static final int IEND = 0x49454e44;
    private static final int TRNS = 0x74524e53;

    private ThumbnailPng() {}

    static byte[] canonicalize(InputStream input) throws IOException {
        var source = input.readNBytes(MAX_BYTES + 1);
        if (source.length > MAX_BYTES) {
            throw new ThumbnailTooLargeException();
        }
        if (source.length < SIGNATURE.length || !Arrays.equals(SIGNATURE, 0, SIGNATURE.length,
                source, 0, SIGNATURE.length)) {
            throw invalidPng();
        }
        var png = rewrite(imageChunks(source));
        if (png.length > MAX_BYTES) {
            throw new ThumbnailTooLargeException();
        }
        return png;
    }

    private static byte[] imageChunks(byte[] source) {
        var buffer = ByteBuffer.wrap(source).position(SIGNATURE.length);
        var clean = new ByteArrayOutputStream(source.length);
        clean.writeBytes(SIGNATURE);
        var crc = new CRC32();
        boolean hasImageData = false;
        while (buffer.remaining() >= 12) {
            int start = buffer.position();
            int length = buffer.getInt();
            int type = buffer.getInt();
            if (length < 0 || length > buffer.remaining() - 4) {
                throw invalidPng();
            }
            if (start == SIGNATURE.length) {
                if (type != IHDR || length != 13) {
                    throw invalidPng();
                }
                int width = buffer.getInt(buffer.position());
                int height = buffer.getInt(buffer.position() + 4);
                if (width < 1 || height < 1 || width > MAX_EDGE || height > MAX_EDGE) {
                    throw new InvalidThumbnailException("Use a PNG thumbnail at most 512 × 512 pixels.");
                }
            } else if (type == IHDR) {
                throw invalidPng();
            }
            crc.reset();
            crc.update(source, start + 4, length + 4);
            buffer.position(buffer.position() + length);
            if ((int) crc.getValue() != buffer.getInt()) {
                throw invalidPng();
            }
            switch (type) {
                case IHDR, PLTE, IDAT, TRNS, IEND -> clean.write(source, start, length + 12);
                default -> {
                    // Strip ancillary chunks before decoding, including compressed text and profiles.
                    if ((type & 0x20000000) == 0) {
                        throw invalidPng();
                    }
                }
            }
            hasImageData |= type == IDAT;
            if (type == IEND && length == 0 && !buffer.hasRemaining() && hasImageData) {
                return clean.toByteArray();
            }
            if (type == IEND) {
                break;
            }
        }
        throw invalidPng();
    }

    private static byte[] rewrite(byte[] source) {
        var output = new ByteArrayOutputStream();
        try {
            var reader = new PngReader(new ByteArrayInputStream(source));
            try {
                var writer = new PngWriter(output, reader.imgInfo);
                try {
                    writer.copyChunksFrom(reader.getChunksList(),
                            ChunkCopyBehaviour.COPY_PALETTE | ChunkCopyBehaviour.COPY_TRANSPARENCY);
                    for (int row = 0; row < reader.imgInfo.rows; row++) {
                        writer.writeRow(reader.readRow());
                    }
                    reader.end();
                    writer.end();
                } finally {
                    writer.close();
                }
            } finally {
                reader.close();
            }
        } catch (RuntimeException malformed) {
            throw invalidPng();
        }
        return output.toByteArray();
    }

    private static InvalidThumbnailException invalidPng() {
        return new InvalidThumbnailException("The thumbnail is not a readable PNG image.");
    }
}
