package com.tallyjob.shared.web;

import java.util.List;

/** Generic paginated API response DTO free of Spring Data or JPA types. */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {}
