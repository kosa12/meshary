package io.meshary.controller;

import io.meshary.exception.BlobStorageException;
import io.meshary.exception.BlobTooLargeException;
import io.meshary.exception.InvalidUploadException;
import io.meshary.exception.UploadBusyException;
import io.meshary.model.AccountPrincipal;
import io.meshary.model.DraftFile;
import io.meshary.model.FileMetadata;
import io.meshary.model.FileMetadataReport;
import io.meshary.model.UploadPath;
import io.meshary.service.DraftFiles;
import io.meshary.service.UploadPolicy;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequestMapping("/api/v1/models/{model}/drafts/{draft}/files")
class DraftFileController {

    private final DraftFiles files;
    private final UploadPolicy policy;
    private final Semaphore uploads = new Semaphore(2);

    DraftFileController(DraftFiles files, UploadPolicy policy) {
        this.files = files;
        this.policy = policy;
    }

    @GetMapping
    List<DraftFile> list(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID draft) {
        return files.list(principal.getId(), model, draft);
    }

    @PutMapping(path = "/{file}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<DraftFile> upload(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID draft, @PathVariable UUID file, @RequestHeader(value = "X-Meshary-Path", required = false)
            String encodedPath, @RequestHeader(value = "X-Meshary-Replaces", required = false) UUID replaces,
            MultipartHttpServletRequest request) {
        var owner = principal.getId();
        var existing = files.findForUpload(owner, model, draft, file);
        if (existing.isPresent()) {
            return ResponseEntity.ok(existing.get());
        }
        var path = UploadPath.parse(encodedPath);
        policy.requirePermitted(path);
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
                return ResponseEntity.status(HttpStatus.CREATED).body(files.attach(owner, model, draft, file, path, input, replaces));
            }
        } catch (MaxUploadSizeExceededException failure) {
            throw new BlobTooLargeException(policy.maxFileBytes());
        } catch (MultipartException failure) {
            throw new InvalidUploadException("The file upload could not be read. Try again with a valid multipart request.");
        } catch (IOException failure) {
            throw new BlobStorageException(failure);
        } finally {
            uploads.release();
        }
    }

    @PostMapping("/{file}/restore")
    @ResponseStatus(HttpStatus.CREATED)
    DraftFile restore(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model, @PathVariable UUID draft,
            @PathVariable UUID file, @RequestParam UUID revision, @RequestParam UUID source,
            @RequestParam(required = false) UUID replaces) {
        return files.restore(principal.getId(), model, draft, file, revision, source, replaces);
    }

    @PutMapping(path = "/{file}/metadata", consumes = MediaType.APPLICATION_JSON_VALUE)
    FileMetadata saveMetadata(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID draft, @PathVariable UUID file, @RequestBody FileMetadataReport report) {
        return files.saveMetadata(principal.getId(), model, draft, file, report);
    }

    @DeleteMapping("/{file}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model, @PathVariable UUID draft,
            @PathVariable UUID file) {
        files.remove(principal.getId(), model, draft, file);
    }

    @GetMapping("/{file}")
    void download(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID model,
            @PathVariable UUID draft, @PathVariable UUID file, HttpServletResponse response) throws IOException {
        FileResponses.send(files.open(principal.getId(), model, draft, file), response);
    }
}
