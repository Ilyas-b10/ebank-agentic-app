package com.ebank.credit.web;

import com.ebank.credit.dto.CreditRequestDto;
import com.ebank.credit.dto.CreditStatsDto;
import com.ebank.credit.dto.DecisionRequest;
import com.ebank.credit.dto.SubmitCreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import com.ebank.credit.security.AccessGuard;
import com.ebank.credit.security.CurrentUser;
import com.ebank.credit.security.Role;
import com.ebank.credit.services.CreditRequestService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

@RestController
@RequestMapping("/api/credits")
public class CreditRequestController {

    private final CreditRequestService service;
    private final AccessGuard guard;

    public CreditRequestController(CreditRequestService service, AccessGuard guard) {
        this.service = service;
        this.guard = guard;
    }

    /** CLIENT : depot depuis Angular. Le client est celui de l'identite serveur, jamais celui du corps. */
    @PostMapping
    public ResponseEntity<CreditRequestDto> submit(@RequestBody SubmitCreditRequest body) {
        CurrentUser user = guard.require(Role.CLIENT);
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Corps manquant");
        }
        var created = service.submit(user.clientId(), body.amount(), body.durationMonths(), Channel.ANGULAR);
        return ResponseEntity.status(HttpStatus.CREATED).body(CreditRequestDto.from(created));
    }

    /** CLIENT : ses propres demandes uniquement. */
    @GetMapping("/me")
    public List<CreditRequestDto> myRequests() {
        CurrentUser user = guard.require(Role.CLIENT);
        return service.findByClient(user.clientId()).stream().map(CreditRequestDto::from).toList();
    }

    /** CONSEILLER : toutes les demandes, filtrables. */
    @GetMapping
    public List<CreditRequestDto> all(@RequestParam(required = false) CreditStatus status,
                                      @RequestParam(required = false) Channel channel,
                                      @RequestParam(required = false) Long clientId,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        guard.require(Role.CONSEILLER);
        return service.search(status, channel, clientId, from, to).stream().map(CreditRequestDto::from).toList();
    }

    /** CONSEILLER : accepter ou refuser (motif obligatoire pour un refus). */
    @PutMapping("/{id}/decision")
    public CreditRequestDto decide(@PathVariable Long id, @RequestBody DecisionRequest body) {
        guard.require(Role.CONSEILLER);
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Corps manquant");
        }
        return CreditRequestDto.from(service.decide(id, body.decision(), body.reason()));
    }

    /** CONSEILLER : indicateurs du tableau de bord, filtres par periode de depot. */
    @GetMapping("/stats")
    public CreditStatsDto stats(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        guard.require(Role.CONSEILLER);
        return service.stats(from, to);
    }
}
