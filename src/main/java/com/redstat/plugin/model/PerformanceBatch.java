package com.redstat.plugin.model;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.util.List;
import java.util.Objects;

/** Canonical batched envelope: {@code {"samples": [...]}}. */
public record PerformanceBatch(@SerializedName("samples") List<PerformanceSample> samples) {

    private static final Gson GSON = new Gson();

    public PerformanceBatch {
        samples = List.copyOf(Objects.requireNonNull(samples, "samples"));
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    /** Convenience for the ingest client: wrap a list and serialize in one call. */
    public static String toJson(List<PerformanceSample> samples) {
        return new PerformanceBatch(samples).toIngestJson();
    }

    /** Canonical ingest body: strict-schema-compatible `{ "samples": [...] }`. */
    public String toIngestJson() {
        com.google.gson.JsonObject root = new com.google.gson.JsonObject();
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        for (PerformanceSample sample : samples) {
            arr.add(sample.toIngestJson());
        }
        root.add("samples", arr);
        return GSON.toJson(root);
    }
}
