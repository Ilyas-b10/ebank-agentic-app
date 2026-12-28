/**
 * Toutes les requetes passent par la gateway (routage dynamique Eureka :
 * /<nom-du-service-en-minuscules>/**).
 */
export const environment = {
  production: false,
  gatewayUrl: 'http://localhost:8888',
  /** Keycloak (docker-compose) : realm ebank, client public ebank-angular (code + PKCE). */
  auth: {
    authority: 'http://localhost:8080/realms/ebank',
    clientId: 'ebank-angular',
  },
  api: {
    customers: '/customer-service/api/customers',
    me: '/customer-service/api/customers/me',
    accounts: '/ebank-service/api/accounts',
    myAccounts: '/ebank-service/api/accounts/me',
    chatStream: '/ebank-chatbot-service/api/chat/stream',
    chat: '/ebank-chatbot-service/api/chat',
    credits: '/credit-service/api/credits',
    telegram: '/credit-service/api/telegram',
    analytics: '/analytics-service/api/analytics',
    statements: '/statement-service/api/statements',
  },
};
