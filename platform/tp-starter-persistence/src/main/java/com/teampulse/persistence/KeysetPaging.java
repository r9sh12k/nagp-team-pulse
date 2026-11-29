package com.teampulse.persistence;

import com.teampulse.web.pagination.Cursor;
import com.teampulse.web.pagination.CursorPage;
import com.teampulse.web.pagination.PageQuery;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Function;

/**
 * Keyset (cursor) pagination over {@link BaseEntity} with the stable sort
 * {@code createdAt desc, id desc} (Backend.md §8.1). Unlike offset paging it stays stable while rows
 * are inserted and costs the same for every page.
 */
public final class KeysetPaging {

    /** The one sort order all list endpoints use. */
    public static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private KeysetPaging() {
    }

    /** Rows strictly after the cursor in {@link #NEWEST_FIRST} order. */
    public static <T extends BaseEntity> Specification<T> after(Cursor cursor) {
        return (root, query, cb) -> cb.or(
                cb.lessThan(root.get("createdAt"), cursor.createdAt()),
                cb.and(cb.equal(root.get("createdAt"), cursor.createdAt()), cb.lessThan(root.get("id"), cursor.id())));
    }

    /**
     * Executes one page of {@code filter}.
     *
     * @param repository a repository implementing {@link JpaSpecificationExecutor}
     * @param filter     business filters (already validated)
     * @param page       limit + cursor
     * @param mapper     entity → API representation
     */
    public static <T extends BaseEntity, R> CursorPage<R> page(JpaSpecificationExecutor<T> repository,
                                                               Specification<T> filter, PageQuery page,
                                                               Function<T, R> mapper) {
        Specification<T> effective = page.cursor() == null ? filter : filter.and(after(page.cursor()));
        List<T> rows = repository.findBy(effective, q -> q.sortBy(NEWEST_FIRST).limit(page.fetchSize()).all());
        return CursorPage.fromOverfetch(rows, page.limit(), KeysetPaging::cursorOf, mapper);
    }

    /** Cursor of an entity, truncated to the microsecond precision PostgreSQL stores. */
    public static Cursor cursorOf(BaseEntity entity) {
        Instant createdAt = entity.getCreatedAt() == null ? Instant.EPOCH : entity.getCreatedAt();
        return new Cursor(createdAt.truncatedTo(ChronoUnit.MICROS), entity.getId());
    }
}
