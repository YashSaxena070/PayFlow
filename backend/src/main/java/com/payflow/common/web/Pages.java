package com.payflow.common.web;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Bounded pagination for list endpoints. */
public final class Pages {

    public static final int MAX_PAGE_SIZE = 100;

    private Pages() {
    }

    public static Pageable of(Integer page, Integer size, Sort sort) {
        int p = page == null || page < 0 ? 0 : page;
        int s = size == null || size <= 0 ? 25 : Math.min(size, MAX_PAGE_SIZE);
        return PageRequest.of(p, s, sort);
    }

    public static Pageable newestFirst(Integer page, Integer size) {
        return of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
    }
}
