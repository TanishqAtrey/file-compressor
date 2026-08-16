package com.jcompress.exception;

/** Thrown when an archive is malformed, corrupt, or fails integrity verification. */
public class ArchiveFormatException extends Exception {

    private static final long serialVersionUID = 1L;

    public ArchiveFormatException(String message) {
        super(message);
    }

    public ArchiveFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
