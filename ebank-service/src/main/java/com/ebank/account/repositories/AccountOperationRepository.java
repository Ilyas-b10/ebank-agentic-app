package com.ebank.account.repositories;

import com.ebank.account.entities.AccountOperation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Date;
import java.util.List;

public interface AccountOperationRepository extends JpaRepository<AccountOperation, Long> {

    List<AccountOperation> findByBankAccountIdOrderByIdDesc(String bankAccountId);

    /** Comptes ayant au moins une operation dans [start, end), tries (pagination stable pour le job des releves). */
    @Query(value = "select distinct o.bankAccount.id from AccountOperation o "
            + "where o.operationDate >= :start and o.operationDate < :end order by o.bankAccount.id",
            countQuery = "select count(distinct o.bankAccount.id) from AccountOperation o "
                    + "where o.operationDate >= :start and o.operationDate < :end")
    Page<String> findActiveAccountIds(@Param("start") Date start, @Param("end") Date end, Pageable pageable);
}
