package com.veriledger.common.response;

import org.springframework.data.domain.Page;

import java.util.ArrayList;
import java.util.List;

public record PagedResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last
) {
    public static <T> PagedResponse<T> from(Page<T> springPage) {
        return new PagedResponse<>(
                new ArrayList<>(springPage.getContent()),
                springPage.getNumber(),
                springPage.getSize(),
                springPage.getTotalElements(),
                springPage.getTotalPages(),
                springPage.isFirst(),
                springPage.isLast()
        );
    }

    public static <T> PagedResponse<T> of(List<T> items, int page, int size, long totalElements) {
        int safeSize = Math.max(1, size);
        int totalPages = (int) Math.ceil((double) totalElements / safeSize);
        return new PagedResponse<>(
                new ArrayList<>(items),
                page,
                safeSize,
                totalElements,
                totalPages,
                page <= 0,
                page + 1 >= Math.max(1, totalPages)
        );
    }
}
