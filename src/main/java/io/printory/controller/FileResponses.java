package io.printory.controller;

import io.printory.service.DraftFiles;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static java.nio.charset.StandardCharsets.UTF_8;

final class FileResponses {

    private FileResponses() {}

    /** Streams a stored file as a private attachment and always closes its input. */
    static void send(DraftFiles.Download download, HttpServletResponse response) throws IOException {
        try (var input = download.input()) {
            var path = download.file().path();
            var filename = path.substring(path.lastIndexOf('/') + 1);
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename(filename, UTF_8).build().toString());
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
            response.setContentLengthLong(download.file().sizeBytes());
            input.transferTo(response.getOutputStream());
        }
    }
}
