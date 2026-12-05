package io.printory.controller;

import io.printory.exception.BlobStorageException;
import io.printory.exception.BlobTooLargeException;
import io.printory.exception.InvalidUploadException;
import io.printory.exception.UploadBusyException;
import io.printory.model.AccountPrincipal;
import io.printory.model.DraftFile;
import io.printory.model.FileMetadata;
import io.printory.model.FileMetadataReport;
import io.printory.model.UploadPath;
import io.printory.service.DraftFiles;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import static java.nio.charset.StandardCharsets.UTF_8;

@RestController
@RequestMapping("/api/v1/models/{model}/drafts/{draft}/files")
class DraftFileController {

    private final DraftFiles files;
    private final long maxBlobBytes;
    private final Semaphore uploads = new Semaphore(2);

    DraftFileController(DraftFiles files, @Value("${printory.storage.max-blob-bytes}") long maxBlobBytes) {
        this.files = files;
        this.maxBlobBytes = maxBlobBytes;
    }

    @GetMapping
    List<DraftFile> list(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID draft) {
        return files.list(principal.getId(), model, draft);
    }

    @PutMapping(path = "/{file}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<DraftFile> upload(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID draft, @PathVariable UUID file, @RequestHeader(value = "X-Printory-Path", required = false)
            String encodedPath, MultipartHttpServletRequest request) {
        var owner = principal.getId();
        var existing = files.findForUpload(owner, model, draft, file);
        if (existing.isPresent()) {
            return ResponseEntity.ok(existing.get());
        }
        var path = UploadPath.parse(encodedPath);
        if (!uploads.tryAcquire()) {
            throw new UploadBusyException();
        }
        try {
            var parts = request.getMultiFileMap();
            var uploadsForFile = parts.get("file");
            if (parts.size() != 1 || uploadsForFile == null || uploadsForFile.size() != 1
                    || uploadsForFile.getFirst().isEmpty()) {
                throw new InvalidUploadException("Send exactly one non-empty file in the multipart field 'file'.");
            }
            try (var input = uploadsForFile.getFirst().getInputStream()) {
                return ResponseEntity.status(HttpStatus.CREATED).body(files.attach(owner, model, draft, file, path, input));
            }
        } catch (MaxUploadSizeExceededException failure) {
            throw new BlobTooLargeException(maxBlobBytes);
        } catch (MultipartException failure) {
            throw new InvalidUploadException("The file upload could not be read. Try again with a valid multipart request.");
        } catch (IOException failure) {
            throw new BlobStorageException(failure);
        } finally {
            uploads.release();
        }
    }

    @PutMapping(path = "/{file}/metadata", consumes = MediaType.APPLICATION_JSON_VALUE)
    FileMetadata saveMetadata(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID draft, @PathVariable UUID file, @RequestBody FileMetadataReport report) {
        return files.saveMetadata(principal.getId(), model, draft, file, report);
    }

    @GetMapping("/{file}")
    void download(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID draft, @PathVariable UUID file, HttpServletResponse response) throws IOException {
        var download = files.open(principal.getId(), model, draft, file);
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
