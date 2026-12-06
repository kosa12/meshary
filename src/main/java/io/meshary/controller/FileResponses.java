package io.meshary.controller;

import io.meshary.service.DraftFiles;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static java.nio.charset.StandardCharsets.UTF_8;

final class FileResponses {

    private FileResponses() {}

    /** Streams a draft file, which can still change, so browsers must not keep a copy. */
    static void send(DraftFiles.Download download, HttpServletResponse response) throws IOException {
        send(download, response, "no-store");
    }

    /** Streams a published file. A revision never changes, so the browser may keep its own private copy for a year. */
    static void sendPublished(DraftFiles.Download download, HttpServletResponse response) throws IOException {
        send(download, response, "private, max-age=31536000, immutable");
    }

    /** Streams a stored file as an attachment and always closes its input. */
    private static void send(DraftFiles.Download download, HttpServletResponse response, String cacheControl)
            throws IOException {
        try (var input = download.input()) {
            var path = download.file().path();
            var filename = path.substring(path.lastIndexOf('/') + 1);
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename(filename, UTF_8).build().toString());
            response.setHeader(HttpHeaders.CACHE_CONTROL, cacheControl);
            response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
            response.setContentLengthLong(download.file().sizeBytes());
            input.transferTo(response.getOutputStream());
        }
    }
}
