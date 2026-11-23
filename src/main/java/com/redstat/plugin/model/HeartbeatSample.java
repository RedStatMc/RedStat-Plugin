package com.redstat.plugin.model;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.util.Objects;

/** A single online-count sample matching {@code HeartbeatIn}. No IP data. */
public record HeartbeatSample(
        @SerializedName("online_count") int onlineCount,
        @SerializedName("occurred_at") String occurredAt
) {

    private static final Gson GSON = new Gson();

    public HeartbeatSample {
        if (onlineCount < 0) {
            throw new IllegalArgumentException("onlineCount must be >= 0");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    public String toJson() {
        return GSON.toJson(this);
    }
}
