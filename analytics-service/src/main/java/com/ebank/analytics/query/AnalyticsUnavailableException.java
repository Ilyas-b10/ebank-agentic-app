package com.ebank.analytics.query;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** Le flux Kafka Streams n'est pas (encore) interrogeable : 503, le client peut reessayer. */
@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
public class AnalyticsUnavailableException extends RuntimeException {

    public AnalyticsUnavailableException(String message) {
        super(message);
    }
}
