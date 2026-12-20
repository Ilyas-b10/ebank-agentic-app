package com.ebank.analytics.web;

import com.ebank.analytics.query.AnalyticsDtos.AccountWindowsDto;
import com.ebank.analytics.query.AnalyticsDtos.SummaryDto;
import com.ebank.analytics.query.AnalyticsQueryService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;

/** Indicateurs des operations bancaires, reserves au conseiller. Dates au format ISO-8601 (ex. 2026-12-20T10:00:00Z). */
@RestController
@RequestMapping("/api/analytics")
@PreAuthorize("hasRole('CONSEILLER')")
public class AnalyticsController {

    private final AnalyticsQueryService queries;
    private final LiveOperationsHub hub;

    public AnalyticsController(AnalyticsQueryService queries, LiveOperationsHub hub) {
        this.queries = queries;
        this.hub = hub;
    }

    /** Totaux, detail par categorie, serie temporelle et comptes les plus actifs (defaut : dernieres 24 h). */
    @GetMapping("/summary")
    public SummaryDto summary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return queries.summary(from, to);
    }

    /** Fenetres d'un compte : nombre d'operations, debits et credits cumules par fenetre. */
    @GetMapping("/accounts/{accountId}")
    public AccountWindowsDto account(@PathVariable String accountId,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return queries.account(accountId, from, to);
    }

    /** Flux temps reel (SSE) : un evenement "operation" par operation prise en compte. */
    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return hub.subscribe();
    }
}
