package io.printory.repository;

import io.printory.model.FileMetadata;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import static io.printory.database.generated.Tables.FILE_METADATA;

@Repository
@RequiredArgsConstructor
public class FileMetadataRepository {

    public record Key(UUID blobId, String parser) {}

    private final DSLContext database;

    public void save(UUID owner, UUID blob, String parser, FileMetadata metadata) {
        var dimensions = metadata.dimensions();
        database.insertInto(FILE_METADATA)
                .set(FILE_METADATA.OWNER_ID, owner.toString()).set(FILE_METADATA.BLOB_ID, blob.toString())
                .set(FILE_METADATA.PARSER, parser).set(FILE_METADATA.PARSER_VERSION, metadata.parserVersion())
                .set(FILE_METADATA.STATUS, metadata.status()).set(FILE_METADATA.ERROR, metadata.error())
                .set(FILE_METADATA.DIMENSION_X, dimensions == null ? null : dimensions.get(0))
                .set(FILE_METADATA.DIMENSION_Y, dimensions == null ? null : dimensions.get(1))
                .set(FILE_METADATA.DIMENSION_Z, dimensions == null ? null : dimensions.get(2))
                .set(FILE_METADATA.UNIT, metadata.unit()).set(FILE_METADATA.TRIANGLES, metadata.triangles())
                .set(FILE_METADATA.OBJECT_COUNT, metadata.objects()).set(FILE_METADATA.UPDATED_AT, metadata.updatedAt())
                .onConflict(FILE_METADATA.OWNER_ID, FILE_METADATA.BLOB_ID, FILE_METADATA.PARSER).doUpdate()
                .set(FILE_METADATA.PARSER_VERSION, metadata.parserVersion()).set(FILE_METADATA.STATUS, metadata.status())
                .set(FILE_METADATA.ERROR, metadata.error())
                .set(FILE_METADATA.DIMENSION_X, dimensions == null ? null : dimensions.get(0))
                .set(FILE_METADATA.DIMENSION_Y, dimensions == null ? null : dimensions.get(1))
                .set(FILE_METADATA.DIMENSION_Z, dimensions == null ? null : dimensions.get(2))
                .set(FILE_METADATA.UNIT, metadata.unit()).set(FILE_METADATA.TRIANGLES, metadata.triangles())
                .set(FILE_METADATA.OBJECT_COUNT, metadata.objects()).set(FILE_METADATA.UPDATED_AT, metadata.updatedAt())
                .execute();
    }

    public Map<Key, FileMetadata> find(UUID owner, Collection<UUID> blobs) {
        var found = new HashMap<Key, FileMetadata>();
        if (blobs.isEmpty()) {
            return found;
        }
        // Explicit columns avoid generated-record reflection, which the native image does not include.
        database.select(FILE_METADATA.BLOB_ID, FILE_METADATA.PARSER, FILE_METADATA.STATUS, FILE_METADATA.PARSER_VERSION,
                        FILE_METADATA.DIMENSION_X, FILE_METADATA.DIMENSION_Y, FILE_METADATA.DIMENSION_Z, FILE_METADATA.UNIT,
                        FILE_METADATA.TRIANGLES, FILE_METADATA.OBJECT_COUNT, FILE_METADATA.ERROR, FILE_METADATA.UPDATED_AT)
                .from(FILE_METADATA).where(FILE_METADATA.OWNER_ID.eq(owner.toString())
                        .and(FILE_METADATA.BLOB_ID.in(blobs.stream().map(UUID::toString).toList())))
                .fetch().forEach(row -> {
                    var x = row.get(FILE_METADATA.DIMENSION_X);
                    found.put(new Key(UUID.fromString(row.get(FILE_METADATA.BLOB_ID)), row.get(FILE_METADATA.PARSER)),
                            new FileMetadata(row.get(FILE_METADATA.STATUS), row.get(FILE_METADATA.PARSER_VERSION),
                                    x == null ? null : List.of(x, row.get(FILE_METADATA.DIMENSION_Y), row.get(FILE_METADATA.DIMENSION_Z)),
                                    row.get(FILE_METADATA.UNIT), row.get(FILE_METADATA.TRIANGLES),
                                    row.get(FILE_METADATA.OBJECT_COUNT), row.get(FILE_METADATA.ERROR),
                                    row.get(FILE_METADATA.UPDATED_AT)));
                });
        return found;
    }
}
