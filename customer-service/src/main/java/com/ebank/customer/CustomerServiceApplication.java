package com.ebank.customer;

import com.ebank.customer.entities.Customer;
import com.ebank.customer.repositories.CustomerRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class CustomerServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CustomerServiceApplication.class, args);
    }

    @Bean
    CommandLineRunner start(CustomerRepository customerRepository) {
        return args -> {
            // Mohamed (id 1) et Hassan (id 2) sont relies aux comptes Keycloak de demo client1 et client2
            Customer mohamed = new Customer(null, "Mohamed", "mohamed@gmail.com");
            mohamed.setKeycloakUsername("client1");
            customerRepository.save(mohamed);
            Customer hassan = new Customer(null, "Hassan", "hassan@gmail.com");
            hassan.setKeycloakUsername("client2");
            customerRepository.save(hassan);
            customerRepository.save(new Customer(null, "Najat", "najat@gmail.com"));
            customerRepository.save(new Customer(null, "Imane", "imane@gmail.com"));
            customerRepository.findAll().forEach(c ->
                    System.out.println("Customer inserted : " + c.getId() + " - " + c.getName() + " - " + c.getEmail()));
        };
    }
}
