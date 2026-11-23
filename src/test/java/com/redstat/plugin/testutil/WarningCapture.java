package com.redstat.plugin.testutil;

import com.redstat.plugin.logging.WarningLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** In-memory log handler so tests can assert on warnings without printing them. */
public final class WarningCapture {

    private final List<String> messages = new ArrayList<>();
    public final Logger logger = Logger.getLogger("redstat-capture-" + System.nanoTime());

    public WarningCapture() {
        logger.setUseParentHandlers(false);
        logger.setLevel(Level.ALL);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                messages.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
    }

    /** Zero-second window: every warning is emitted, so counts are meaningful. */
    public WarningLogger warnings() {
        return new WarningLogger(logger, 0L);
    }

    public List<String> messages() {
        return List.copyOf(messages);
    }

    public boolean contains(String needle) {
        return messages.stream().anyMatch(message -> message.contains(needle));
    }
}
