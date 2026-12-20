/** customer-service : entite Customer (GET /api/customers). */
export interface Customer {
  id: number;
  name: string;
  email: string;
  /** Compte Keycloak relie (ex. client1), si le client en a un. */
  keycloakUsername?: string | null;
}
