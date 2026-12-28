package com.ebank.statement.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MonthlyStatementRepository extends JpaRepository<MonthlyStatement, Long> {

    boolean existsByAccountIdAndMonth(String accountId, String month);

    List<MonthlyStatement> findByCustomerIdOrderByMonthDescAccountTypeAscAccountIdAsc(Long customerId);

    Optional<MonthlyStatement> findByIdAndCustomerId(Long id, Long customerId);
}
