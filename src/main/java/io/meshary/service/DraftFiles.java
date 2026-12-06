package io.meshary.service;

import io.meshary.exception.DraftFileNotFoundException;
import io.meshary.exception.DraftNotFoundException;
import io.meshary.exception.QuotaExceededException;
import io.meshary.exception.RevisionNotFoundException;
import io.meshary.model.DraftFile;
import io.meshary.model.FileMetadata;
import io.meshary.model.FileMetadataReport;
import io.meshary.model.StoredBlob;
import io.meshary.model.UploadPath;
import io.meshary.repository.AccountRepository;
import io.meshary.repository.DraftFileRepository;
import io.meshary.repository.FileMetadataRepository;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class DraftFiles {

    private final DraftFileRepository files;
    private final BlobStore blobs;
    private final FileMetadataRepository metadata;
    private final UploadPolicy policy;
    private final AccountRepository accounts;

    public List<DraftFile> list(UUID owner, UUID model, UUID draft) {
        requireDraft(owner, model, draft);
        return withMetadata(owner, files.list(owner, model, draft));
    }

    /** The files of a published revision, read-only. */
    public List<DraftFile> listPublished(UUID owner, UUID model, UUID revision) {
        if (!files.publishedExists(owner, model, revision)) {
            throw new RevisionNotFoundException();
        }
        return withMetadata(owner, files.listPublished(owner, model, revision));
    }

    public Download openPublished(UUID owner, UUID model, UUID revision, UUID id) {
        var entry = files.findPublished(owner, model, revision, id).orElseThrow(DraftFileNotFoundException::new);
        return new Download(entry.file(), blobs.open(owner, entry.blobId()));
    }

    private List<DraftFile> withMetadata(UUID owner, List<DraftFileRepository.Entry> entries) {
        var stored = metadata.find(owner, entries.stream().map(DraftFileRepository.Entry::blobId).distinct().toList());
        return entries.stream().map(entry -> {
            var file = entry.file();
            var parser = FileMetadataReport.parserFor(file.path(), false);
            return file.withMetadata(parser == null ? null : stored.get(new FileMetadataRepository.Key(entry.blobId(), parser)));
        }).toList();
    }

    public FileMetadata saveMetadata(UUID owner, UUID model, UUID draft, UUID id, FileMetadataReport report) {
        requireDraft(owner, model, draft);
        var entry = files.find(owner, model, draft, id).orElseThrow(DraftFileNotFoundException::new);
        var parser = FileMetadataReport.parserFor(entry.file().path());
        var result = report.validate(parser, System.currentTimeMillis());
        metadata.save(owner, entry.blobId(), parser, result);
        return result;
    }

    public Optional<DraftFile> findForUpload(UUID owner, UUID model, UUID draft, UUID id) {
        requireDraft(owner, model, draft);
        return files.find(owner, model, draft, id).map(DraftFileRepository.Entry::file);
    }

    public DraftFile attach(UUID owner, UUID model, UUID draft, UUID id, UploadPath path, InputStream input) {
        requireDraft(owner, model, draft);
        var blob = blobs.store(owner, input, policy.maxFileBytes());
        requireQuota(owner, blob);
        var file = files.attachReadyBlob(owner, model, draft, id, path, blob.id());
        // The path was validated to contain no control characters, so it is safe to log.
        log.info("File uploaded: model={} file={} path={} kind={} bytes={} owner={}", model, file.id(), file.path(), file.kind(),
                file.sizeBytes(), owner);
        return file;
    }

    /** A file the account already stores costs nothing. Two simultaneous uploads can overshoot by one file each. */
    private void requireQuota(UUID owner, StoredBlob blob) {
        var quota = accounts.findQuota(owner).orElse(null);
        if (quota != null && !accounts.isReferenced(owner, blob.id())) {
            var used = accounts.usedBytes(owner);
            if (used + blob.sizeBytes() > quota) {
                throw new QuotaExceededException(used, quota);
            }
        }
    }

    public void remove(UUID owner, UUID model, UUID draft, UUID id) {
        requireDraft(owner, model, draft);
        if (!files.remove(owner, model, draft, id)) {
            throw new DraftFileNotFoundException();
        }
        log.info("File removed from draft: model={} draft={} file={} owner={}", model, draft, id, owner);
    }

    public Download open(UUID owner, UUID model, UUID draft, UUID id) {
        var entry = files.find(owner, model, draft, id).orElseThrow(DraftFileNotFoundException::new);
        return new Download(entry.file(), blobs.open(owner, entry.blobId()));
    }

    private void requireDraft(UUID owner, UUID model, UUID draft) {
        if (!files.draftExists(owner, model, draft)) {
            throw new DraftNotFoundException();
        }
    }

    public record Download(DraftFile file, InputStream input) {}
}
