package com.ebank.credit.clients;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

/** customer-service via Eureka. Le jeton de l'utilisateur est propage (TokenRelayInterceptor). */
@FeignClient(name = "CUSTOMER-SERVICE")
public interface CustomerClient {

    /** Client relie au compte Keycloak du jeton propage. */
    @GetMapping("/api/customers/me")
    LinkedCustomer me();

    record LinkedCustomer(Long id, String name, String email, String keycloakUsername) {
    }
}
