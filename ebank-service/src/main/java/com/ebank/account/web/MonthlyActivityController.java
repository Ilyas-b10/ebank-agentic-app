package com.ebank.account.web;

import com.ebank.account.dto.MonthlyActivityDtos.MonthlyActivityPage;
import com.ebank.account.services.MonthlyActivityService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;

/** Source de lecture du traitement Spring Batch des releves mensuels. Reserve aux comptes de service. */
@RestController
@RequestMapping("/api/monthly-activity")
@PreAuthorize("hasRole('SERVICE')")
public class MonthlyActivityController {

    static final int MAX_SIZE = 200;

    private final MonthlyActivityService service;

    public MonthlyActivityController(MonthlyActivityService service) {
        this.service = service;
    }

    /** Exemple : GET /api/monthly-activity?month=2026-11&page=0&size=50 */
    @GetMapping
    public MonthlyActivityPage activity(@RequestParam String month,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "50") int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Pagination invalide");
        }
        try {
            return service.activity(YearMonth.parse(month), page, size);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mois invalide (format attendu : AAAA-MM)");
        }
    }
}
