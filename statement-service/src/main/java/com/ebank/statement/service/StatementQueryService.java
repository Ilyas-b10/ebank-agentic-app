package com.ebank.statement.service;

import com.ebank.statement.domain.MonthlyStatementRepository;
import com.ebank.statement.service.StatementDtos.Detail;
import com.ebank.statement.service.StatementDtos.Summary;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Consultation : toujours limitee aux releves d'un client dont l'identite a ete verifiee par l'appelant. */
@Service
@Transactional(readOnly = true)
public class StatementQueryService {

    private final MonthlyStatementRepository repository;

    public StatementQueryService(MonthlyStatementRepository repository) {
        this.repository = repository;
    }

    /** Releves du client, du mois le plus recent au plus ancien. */
    public List<Summary> ofCustomer(Long customerId) {
        return repository.findByCustomerIdOrderByMonthDescAccountTypeAscAccountIdAsc(customerId).stream()
                .map(Summary::from).toList();
    }

    /** 404 si le releve n'existe pas ou appartient a un autre client (reponse identique dans les deux cas). */
    public Detail detail(Long id, Long customerId) {
        return repository.findByIdAndCustomerId(id, customerId).map(Detail::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Relevé " + id + " introuvable"));
    }
}
