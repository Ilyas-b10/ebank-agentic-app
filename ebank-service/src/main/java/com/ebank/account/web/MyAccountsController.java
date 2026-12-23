package com.ebank.account.web;

import com.ebank.account.dto.BankAccountDto;
import com.ebank.account.dto.ClientAccountDtos.MyAccountsDto;
import com.ebank.account.dto.ClientAccountDtos.OwnTransferRequest;
import com.ebank.account.dto.ClientAccountDtos.OwnTransferResult;
import com.ebank.account.enums.OperationType;
import com.ebank.account.security.CurrentCustomerResolver;
import com.ebank.account.services.ClientAccountService;
import com.ebank.account.services.StatementService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * Espace client (role CLIENT) : ses comptes, ses operations. Le client est TOUJOURS celui du jeton
 * (CurrentCustomerResolver) ; aucun identifiant client n'est lu dans la requete. Le compte d'un autre client
 * repond 404, comme un compte inexistant.
 */
@RestController
@RequestMapping("/api/accounts/me")
@PreAuthorize("hasRole('CLIENT')")
public class MyAccountsController {

    protected final ClientAccountService service;
    protected final CurrentCustomerResolver resolver;
    protected final StatementService statements;

    public MyAccountsController(ClientAccountService service, CurrentCustomerResolver resolver,
                                StatementService statements) {
        this.service = service;
        this.resolver = resolver;
        this.statements = statements;
    }

    /** Comptes et soldes du client connecte, avec le solde total. */
    @GetMapping
    public MyAccountsDto myAccounts(Authentication authentication) {
        return service.myAccounts(resolver.customerId(authentication));
    }

    /** Un compte du client et son historique ; type=CREDIT (depots) ou DEBIT (retraits) pour filtrer. */
    @GetMapping("/{id}")
    public BankAccountDto myAccount(@PathVariable String id,
                                    @RequestParam(required = false) OperationType type,
                                    Authentication authentication) {
        return service.myAccount(resolver.customerId(authentication), id, type);
    }

    /**
     * Virement entre deux comptes du client connecte (les deux doivent lui appartenir, sinon 404).
     * Le corps ne porte que les comptes, le montant et un motif facultatif : jamais d'identifiant client.
     */
    @PostMapping("/transfer")
    public OwnTransferResult transfer(@RequestBody(required = false) OwnTransferRequest body,
                                      Authentication authentication) {
        return service.transfer(resolver.customerId(authentication), body);
    }
    /**
     * Releve CSV d'un compte du client, filtrable par dates (yyyy-MM-dd, bornes incluses).
     * Exemple : GET /api/accounts/me/{id}/statement?from=2026-01-01&to=2026-12-31
     */
    @GetMapping(value = "/{id}/statement", produces = "text/csv")
    public ResponseEntity<byte[]> statement(@PathVariable String id,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                            Authentication authentication) {
        StatementService.Statement statement = statements.statement(resolver.customerId(authentication), id, from, to);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(statement.filename()).build().toString())
                .header("X-Operation-Count", String.valueOf(statement.operationCount()))
                .body(statement.content());
    }
}
