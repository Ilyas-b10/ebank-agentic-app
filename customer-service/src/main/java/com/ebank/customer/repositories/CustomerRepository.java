package com.ebank.customer.repositories;

import com.ebank.customer.entities.Customer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    List<Customer> findByNameContainingIgnoreCase(String name);

    Optional<Customer> findByKeycloakUsername(String keycloakUsername);
}
