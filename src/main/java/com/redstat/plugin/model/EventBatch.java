package com.redstat.plugin.model;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.util.List;
import java.util.Objects;

/** The canonical {@code EventBatch} envelope: {@code {"events": [...]}}. */
public record EventBatch(@SerializedName("events") List<RedstatEvent> events) {

    private static final Gson GSON = new Gson();

    public EventBatch {
        events = List.copyOf(Objects.requireNonNull(events, "events"));
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    /** Convenience for the ingest client: wrap a list and serialize in one call. */
    public static String toJson(List<RedstatEvent> events) {
        return new EventBatch(events).toJson();
    }
}
