package com.verifiai.common;

import org.springframework.data.domain.Page;
import java.util.List;

public record PageResult<T>(List<T> items, int page, int size, long total) {
    public static <T> PageResult<T> from(Page<T> result) {
        return new PageResult<>(result.getContent(), result.getNumber(), result.getSize(), result.getTotalElements());
    }
}
