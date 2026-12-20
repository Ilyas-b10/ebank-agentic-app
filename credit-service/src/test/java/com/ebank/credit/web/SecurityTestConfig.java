package com.ebank.credit.web;

import com.ebank.credit.security.ChatbotAccess;
import com.ebank.credit.security.SecurityConfig;
import com.ebank.credit.telegram.TelegramRules;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** Securite de production pour les tests @WebMvcTest (filtres, regle du chatbot, gestion d'erreurs). */
@TestConfiguration
@EnableConfigurationProperties(TelegramRules.class)
@Import({SecurityConfig.class, ChatbotAccess.class, ApiExceptionHandler.class})
class SecurityTestConfig {
}
