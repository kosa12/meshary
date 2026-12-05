package io.printory.repository;

import io.printory.exception.AdminStatisticsUnavailableException;
import io.printory.model.AdminOverview.LibraryUsage;
import java.math.BigDecimal;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jooq.DSLContext;
import org.jooq.Records;
import org.jooq.exception.DataAccessException;
import org.springframework.stereotype.Repository;

import static io.printory.database.generated.Tables.ACCOUNTS;
import static io.printory.database.generated.Tables.BLOBS;
import static io.printory.database.generated.Tables.MODELS;
import static io.printory.database.generated.Tables.REVISION_FILES;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.selectCount;
import static org.jooq.impl.DSL.sum;

@Repository
@RequiredArgsConstructor
@Slf4j
public class LibraryUsageRepository {

    private final DSLContext database;

    public LibraryUsage snapshot() {
        var byteCount = coalesce(sum(BLOBS.SIZE_BYTES), BigDecimal.ZERO).cast(Long.class);
        var logicalBytes = database.select(byteCount).from(REVISION_FILES)
                .join(BLOBS).on(REVISION_FILES.OWNER_ID.eq(BLOBS.OWNER_ID).and(REVISION_FILES.BLOB_ID.eq(BLOBS.ID)));
        var storedOriginalBytes = database.select(byteCount).from(BLOBS).where(BLOBS.STATE.eq(BlobRepository.READY));
        var unavailableOriginals = selectCount().from(BLOBS).where(BLOBS.STATE.in(BlobRepository.MISSING, BlobRepository.BLOCKED));
        try {
            return database.select(field(selectCount().from(ACCOUNTS)), field(selectCount().from(MODELS)),
                            field(selectCount().from(REVISION_FILES)), field(logicalBytes), field(storedOriginalBytes),
                            field(unavailableOriginals))
                    .fetchSingle(Records.mapping(LibraryUsage::new));
        } catch (DataAccessException failure) {
            log.warn("Could not read the library statistics ({})", failure.getClass().getName());
            throw new AdminStatisticsUnavailableException(failure);
        }
    }
}
