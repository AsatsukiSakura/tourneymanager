package com.tourneymanager.common;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        List<FieldIssue> errors
) {
    public record FieldIssue(String field, String message, String code) {
    }

    public static ApiError of(int status, String code, String message, String path) {
        return new ApiError(Instant.now(), status, code, message, path, null);
    }

    public static ApiError validation(String message, String path, List<FieldIssue> issues) {
        return new ApiError(Instant.now(), 400, "VALIDATION_ERROR", message, path, issues);
    }
}
