package io.meshary.service;

import io.meshary.exception.DraftFileNotFoundException;
import io.meshary.exception.DraftNotFoundException;
import io.meshary.exception.RevisionNotFoundException;
import io.meshary.model.DraftFile;
import io.meshary.model.FileMetadata;
import io.meshary.model.FileMetadataReport;
import io.meshary.model.UploadPath;
import io.meshary.model.StoredBlob;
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
        return attach(owner, model, draft, id, path, input, null);
    }

    public DraftFile attach(UUID owner, UUID model, UUID draft, UUID id, UploadPath path, InputStream input, UUID replaces) {
        requireDraft(owner, model, draft);
        var blob = blobs.store(owner, input, policy.maxFileBytes());
        var file = files.attachReadyBlob(owner, model, draft, id, path, blob, replaces);
        // The path was validated to contain no control characters, so it is safe to log.
        log.info("File uploaded: model={} file={} path={} kind={} bytes={} owner={}", model, file.id(), file.path(), file.kind(),
                file.sizeBytes(), owner);
        return file;
    }

    public DraftFile restore(UUID owner, UUID model, UUID draft, UUID id, UUID revision, UUID source, UUID replaces) {
        requireDraft(owner, model, draft);
        var entry = files.findPublished(owner, model, revision, source).orElseThrow(DraftFileNotFoundException::new);
        var file = entry.file();
        return files.attachReadyBlob(owner, model, draft, id, new UploadPath(file.path(), file.kind()),
                new StoredBlob(entry.blobId(), file.sha256(), file.sizeBytes()), replaces);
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
