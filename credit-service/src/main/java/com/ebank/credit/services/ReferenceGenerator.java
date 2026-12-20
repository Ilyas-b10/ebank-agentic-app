package com.ebank.credit.services;

import com.ebank.credit.entities.ReferenceSequence;
import com.ebank.credit.repositories.ReferenceSequenceRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Produit des references lisibles et uniques : CR-2026-0001, CR-2026-0002... */
@Component
public class ReferenceGenerator {

    private final ReferenceSequenceRepository repository;
    private final ReferenceSequenceInitializer initializer;

    public ReferenceGenerator(ReferenceSequenceRepository repository, ReferenceSequenceInitializer initializer) {
        this.repository = repository;
        this.initializer = initializer;
    }

    /** Doit etre appele dans la transaction qui enregistre la demande. */
    @Transactional(propagation = Propagation.MANDATORY)
    public String next(int year) {
        ReferenceSequence sequence = repository.findForUpdate(year).orElseGet(() -> {
            initializer.createIfAbsent(year);
            return repository.findForUpdate(year).orElseThrow();
        });
        return String.format("CR-%d-%04d", year, sequence.next());
    }
}
