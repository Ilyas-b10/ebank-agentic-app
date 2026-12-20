package com.ebank.analytics.streams;

import com.ebank.analytics.config.AnalyticsProperties;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/** Evenements et configuration de test, au format publie par ebank-service. */
public final class TestEvents {

    public static final AnalyticsProperties PROPS = new AnalyticsProperties("ebank.operations", Duration.ofMinutes(1),
            Duration.ofHours(1), Duration.ofDays(7), ZoneId.of("Africa/Casablanca"), Duration.ofMinutes(30), 2);

    private TestEvents() {
    }

    public static String json(String accountId, String type, String category, double amount, Instant date) {
        return json("evt-" + System.nanoTime(), accountId, type, category, amount, date, null);
    }

    public static String json(String eventId, String accountId, String type, String category, double amount,
                              Instant date, String transferId) {
        return """
                {"eventId":"%s","operationId":1,"accountId":"%s","customerId":1,"type":"%s","category":"%s",\
                "amount":%s,"currency":"MAD","transferId":%s,"operationDate":"%s"}"""
                .formatted(eventId, accountId, type, category, amount,
                        transferId == null ? "null" : "\"" + transferId + "\"", date);
    }
}
