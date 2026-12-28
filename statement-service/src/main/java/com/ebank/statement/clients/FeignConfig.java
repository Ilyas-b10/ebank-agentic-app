package com.ebank.statement.clients;

import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Configuration;

/** Active Feign dans une classe dediee : les tests en tranche (@WebMvcTest) ne chargent pas les clients Feign. */
@Configuration
@EnableFeignClients(basePackageClasses = CustomerClient.class)
class FeignConfig {
}
