package io.printory.service;

import io.printory.exception.DraftFileNotFoundException;
import io.printory.exception.DraftNotFoundException;
import io.printory.model.DraftFile;
import io.printory.model.UploadPath;
import io.printory.repository.DraftFileRepository;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DraftFiles {

    private final DraftFileRepository files;
    private final BlobStore blobs;

    public List<DraftFile> list(UUID owner, UUID model, UUID draft) {
        requireDraft(owner, model, draft);
        return files.list(owner, model, draft);
    }

    public Optional<DraftFile> findForUpload(UUID owner, UUID model, UUID draft, UUID id) {
        requireDraft(owner, model, draft);
        return files.find(owner, model, draft, id).map(DraftFileRepository.Entry::file);
    }

    public DraftFile attach(UUID owner, UUID model, UUID draft, UUID id, UploadPath path, InputStream input) {
        requireDraft(owner, model, draft);
        var blob = blobs.store(owner, input);
        return files.attachReadyBlob(owner, model, draft, id, path, blob.id());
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
