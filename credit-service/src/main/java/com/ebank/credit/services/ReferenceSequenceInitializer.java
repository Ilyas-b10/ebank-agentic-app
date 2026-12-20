package com.ebank.credit.services;

import com.ebank.credit.entities.ReferenceSequence;
import com.ebank.credit.repositories.ReferenceSequenceRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Cree le compteur d'une annee dans sa propre transaction (sans effet s'il existe deja). */
@Component
public class ReferenceSequenceInitializer {

    private final ReferenceSequenceRepository repository;

    ReferenceSequenceInitializer(ReferenceSequenceRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createIfAbsent(int year) {
        if (repository.existsById(year)) {
            return;
        }
        try {
            repository.saveAndFlush(new ReferenceSequence(year));
        } catch (DataIntegrityViolationException alreadyCreatedConcurrently) {
            // un autre depot l'a cree en meme temps : rien a faire
        }
    }
}
