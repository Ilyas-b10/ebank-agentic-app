package com.ebank.credit.web;

import com.ebank.credit.dto.CreditRequestDto;
import com.ebank.credit.dto.CreditRulesDto;
import com.ebank.credit.dto.CreditStatsDto;
import com.ebank.credit.dto.DecisionRequest;
import com.ebank.credit.dto.SubmitCreditRequest;
import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import com.ebank.credit.security.CurrentClientResolver;
import com.ebank.credit.services.CreditRequestService;
import com.ebank.credit.services.CreditRules;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

import static com.ebank.security.Roles.CONSEILLER;

/**
 * Demandes de credit. L'identite vient uniquement du JWT : le clientId est resolu cote serveur
 * (CurrentClientResolver), jamais lu dans la requete.
 */
@RestController
@RequestMapping("/api/credits")
public class CreditRequestController {

    private final CreditRequestService service;
    private final CurrentClientResolver clientResolver;
    private final CreditRules rules;

    public CreditRequestController(CreditRequestService service, CurrentClientResolver clientResolver,
                                   CreditRules rules) {
        this.service = service;
        this.clientResolver = clientResolver;
        this.rules = rules;
    }

    /** CLIENT ou CONSEILLER : bornes de saisie (montant max, duree min/max), pour le formulaire Angular. */
    @GetMapping("/rules")
    @PreAuthorize("hasAnyRole('CLIENT', 'CONSEILLER')")
    public CreditRulesDto rules() {
        return CreditRulesDto.from(rules);
    }

    /** CLIENT : depot depuis Angular. */
    @PostMapping
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<CreditRequestDto> submit(@RequestBody(required = false) SubmitCreditRequest body,
                                                   Authentication authentication) {
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Corps manquant");
        }
        Long clientId = clientResolver.clientId(authentication);
        CreditRequest created = service.submit(clientId, body.amount(), body.durationMonths(), Channel.ANGULAR);
        return ResponseEntity.status(HttpStatus.CREATED).body(CreditRequestDto.from(created));
    }

    /** CLIENT : ses propres demandes uniquement. */
    @GetMapping("/me")
    @PreAuthorize("hasRole('CLIENT')")
    public List<CreditRequestDto> myRequests(Authentication authentication) {
        return service.findByClient(clientResolver.clientId(authentication)).stream()
                .map(CreditRequestDto::from).toList();
    }

    /** CONSEILLER : toutes les demandes, filtrables. */
    @GetMapping
    @PreAuthorize("hasRole('CONSEILLER')")
    public List<CreditRequestDto> all(@RequestParam(required = false) CreditStatus status,
                                      @RequestParam(required = false) Channel channel,
                                      @RequestParam(required = false) Long clientId,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.search(status, channel, clientId, from, to).stream().map(CreditRequestDto::from).toList();
    }

    /** Detail : le conseiller voit tout, un client seulement ses propres demandes (403 sinon). */
    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('CLIENT', 'CONSEILLER')")
    public CreditRequestDto one(@PathVariable Long id, Authentication authentication) {
        boolean advisor = authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_" + CONSEILLER));
        CreditRequest request = advisor ? service.get(id)
                : service.getForClient(id, clientResolver.clientId(authentication));
        return CreditRequestDto.from(request);
    }

    /** CONSEILLER : accepter ou refuser (motif obligatoire pour un refus). */
    @PutMapping("/{id}/decision")
    @PreAuthorize("hasRole('CONSEILLER')")
    public CreditRequestDto decide(@PathVariable Long id, @RequestBody(required = false) DecisionRequest body) {
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Corps manquant");
        }
        return CreditRequestDto.from(service.decide(id, body.decision(), body.reason()));
    }

    /** CONSEILLER : indicateurs du tableau de bord, filtres par periode de depot. */
    @GetMapping("/stats")
    @PreAuthorize("hasRole('CONSEILLER')")
    public CreditStatsDto stats(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.stats(from, to);
    }
}
