package com.redstat.plugin.update;

/** A user-safe failure from the plugin update pipeline. Messages are shown in chat. */
public class UpdateException extends Exception {

    public UpdateException(String message) {
        super(message);
    }

    public UpdateException(String message, Throwable cause) {
        super(message, cause);
    }
}
