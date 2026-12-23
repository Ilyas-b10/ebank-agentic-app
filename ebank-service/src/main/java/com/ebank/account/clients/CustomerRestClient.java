package com.ebank.account.clients;

import com.ebank.account.model.Customer;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

@FeignClient(name = "CUSTOMER-SERVICE")
public interface CustomerRestClient {

    @GetMapping("/api/customers/{id}")
    @CircuitBreaker(name = "customerService", fallbackMethod = "getDefaultCustomer")
    Customer findCustomerById(@PathVariable("id") Long id);

    /**
     * Fallback : appele quand customer-service est arrete / indisponible
     * ou quand le circuit est ouvert.
     */
    default Customer getDefaultCustomer(Long id, Exception exception) {
        Customer customer = new Customer();
        customer.setId(id);
        customer.setName("Not Available");
        customer.setEmail("Not Available");
        return customer;
    }

    /**
     * Client relie au compte Keycloak du jeton propage (role CLIENT). Volontairement sans circuit breaker ni valeur
     * par defaut : l'identite d'un client n'est jamais devinee.
     */
    @GetMapping("/api/customers/me")
    Customer me();

    /**
     * Verification stricte de l'existence d'un client (utilisee a la creation d'un compte).
     * Contrairement a findCustomerById, aucune valeur par defaut n'est renvoyee :
     * client inexistant -> 400, customer-service indisponible / circuit ouvert -> 503.
     */
    @GetMapping("/api/customers/{id}")
    @CircuitBreaker(name = "customerService", fallbackMethod = "customerCheckFallback")
    Customer getCustomerOrFail(@PathVariable("id") Long id);

    default Customer customerCheckFallback(Long id, Exception exception) {
        if (exception instanceof FeignException.NotFound) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Customer " + id + " not found");
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "customer-service indisponible : impossible de verifier le client " + id);
    }
}
