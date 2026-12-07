package com.payflow.common.persistence;

import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.Objects;

/**
 * Optional filters for list endpoints. A filter whose value is null is left out of the query entirely, which
 * avoids {@code (:param is null or ...)} JPQL: PostgreSQL cannot infer the type of a null UUID parameter there.
 */
public final class Specs {

    private Specs() {
    }

    /** AND of the given filters; null filters are skipped. */
    @SafeVarargs
    public static <T> Specification<T> allOf(Specification<T>... filters) {
        return (root, query, cb) -> cb.and(Arrays.stream(filters)
                .filter(Objects::nonNull)
                .map(filter -> filter.toPredicate(root, query, cb))
                .filter(Objects::nonNull)
                .toArray(Predicate[]::new));
    }

    public static <T> Specification<T> eq(String attribute, Object value) {
        return value == null ? null : (root, query, cb) -> cb.equal(root.get(attribute), value);
    }

    public static <T> Specification<T> in(String attribute, Collection<?> values) {
        return values == null || values.isEmpty() ? null : (root, query, cb) -> root.get(attribute).in(values);
    }

    public static <T> Specification<T> atOrAfter(String attribute, Instant value) {
        return value == null ? null : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get(attribute), value);
    }

    public static <T> Specification<T> before(String attribute, Instant value) {
        return value == null ? null : (root, query, cb) -> cb.lessThan(root.get(attribute), value);
    }
}
