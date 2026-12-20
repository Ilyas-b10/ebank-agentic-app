/**
 * Toutes les requetes passent par la gateway (routage dynamique Eureka :
 * /<nom-du-service-en-minuscules>/**).
 */
export const environment = {
  production: false,
  gatewayUrl: 'http://localhost:8888',
  api: {
    customers: '/customer-service/api/customers',
    accounts: '/ebank-service/api/accounts',
    chatStream: '/ebank-chatbot-service/api/chat/stream',
  },
};
