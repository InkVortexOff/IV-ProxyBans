package ru.inkvortex.proxybans.service;

public record OperationResult<T>(Status status, T entry) {

    public enum Status {
        SUCCESS,
        ALREADY_EXISTS,
        NOT_FOUND,
        INVALID,
        IMMUNE,
        STORAGE_ERROR
    }

    public static <T> OperationResult<T> success(T entry) {
        return new OperationResult<>(Status.SUCCESS, entry);
    }

    public static <T> OperationResult<T> alreadyExists(T entry) {
        return new OperationResult<>(Status.ALREADY_EXISTS, entry);
    }

    public static <T> OperationResult<T> notFound() {
        return new OperationResult<>(Status.NOT_FOUND, null);
    }

    public static <T> OperationResult<T> invalid() {
        return new OperationResult<>(Status.INVALID, null);
    }

    public static <T> OperationResult<T> immune() {
        return new OperationResult<>(Status.IMMUNE, null);
    }

    public static <T> OperationResult<T> storageError() {
        return new OperationResult<>(Status.STORAGE_ERROR, null);
    }
}
