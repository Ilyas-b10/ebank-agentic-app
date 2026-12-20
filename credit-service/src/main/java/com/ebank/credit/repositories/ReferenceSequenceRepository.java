package com.ebank.credit.repositories;

import com.ebank.credit.entities.ReferenceSequence;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ReferenceSequenceRepository extends JpaRepository<ReferenceSequence, Integer> {

    /** Verrou en ecriture : deux depots simultanes obtiennent des numeros differents. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ReferenceSequence s where s.year = :year")
    Optional<ReferenceSequence> findForUpdate(@Param("year") Integer year);
}
