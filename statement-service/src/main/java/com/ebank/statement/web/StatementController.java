package com.ebank.statement.web;

import com.ebank.statement.batch.StatementRunService;
import com.ebank.statement.batch.StatementRunService.Run;
import com.ebank.statement.clients.CustomerClient.LinkedCustomer;
import com.ebank.statement.pdf.StatementPdf;
import com.ebank.statement.security.CurrentCustomerResolver;
import com.ebank.statement.service.StatementDtos.Detail;
import com.ebank.statement.service.StatementDtos.Summary;
import com.ebank.statement.service.StatementQueryService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

/** Releves mensuels : le client voit et telecharge les siens, le conseiller lance leur generation. */
@RestController
@RequestMapping("/api/statements")
public class StatementController {

    private final StatementQueryService statements;
    private final StatementRunService runs;
    private final StatementPdf pdf;
    private final CurrentCustomerResolver resolver;

    public StatementController(StatementQueryService statements, StatementRunService runs, StatementPdf pdf,
                               CurrentCustomerResolver resolver) {
        this.statements = statements;
        this.runs = runs;
        this.pdf = pdf;
        this.resolver = resolver;
    }

    /** CLIENT : ses propres releves. */
    @GetMapping("/me")
    @PreAuthorize("hasRole('CLIENT')")
    public List<Summary> mine(Authentication authentication) {
        return statements.ofCustomer(resolver.customer(authentication).id());
    }

    /** CLIENT : un de ses releves avec ses operations (404 pour celui d'un autre client). */
    @GetMapping("/me/{id}")
    @PreAuthorize("hasRole('CLIENT')")
    public Detail one(@PathVariable Long id, Authentication authentication) {
        return statements.detail(id, resolver.customer(authentication).id());
    }

    /** CLIENT : PDF d'un de ses releves. */
    @GetMapping("/me/{id}/pdf")
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id, Authentication authentication) {
        LinkedCustomer customer = resolver.customer(authentication);
        Detail detail = statements.detail(id, customer.id());
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(StatementPdf.filename(detail.statement())).build().toString())
                .body(pdf.render(detail, customer.name()));
    }

    /** credit-service uniquement : releves du client relie au chat (outil MCP consulterMesReleves). */
    @GetMapping("/customers/{customerId}")
    @PreAuthorize("hasRole('SERVICE') and authentication.token.claims['azp'] == 'credit-service'")
    public List<Summary> ofCustomer(@PathVariable Long customerId) {
        return statements.ofCustomer(customerId);
    }

    /** CONSEILLER : lance le job pour un mois termine. Exemple : POST /api/statements/runs?month=2026-11 */
    @PostMapping("/runs")
    @PreAuthorize("hasRole('CONSEILLER')")
    public Run run(@RequestParam String month) {
        YearMonth parsed;
        try {
            parsed = YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mois invalide (format attendu : AAAA-MM)");
        }
        return runs.run(parsed, "CONSEILLER");
    }

    /** CONSEILLER : dernieres executions du job. */
    @GetMapping("/runs")
    @PreAuthorize("hasRole('CONSEILLER')")
    public List<Run> history() {
        return runs.history();
    }
}
