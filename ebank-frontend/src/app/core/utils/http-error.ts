import { HttpErrorResponse } from '@angular/common/http';
import { environment } from '../../../environments/environment';

/** Traduit une erreur HTTP en message clair pour l'utilisateur. */
export function toErrorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    const backendMessage =
      typeof error.error === 'object' && error.error?.message ? ` (${error.error.message})` : '';
    switch (error.status) {
      case 0:
        return `Impossible de joindre la gateway (${environment.gatewayUrl}). Vérifiez qu'elle est démarrée et que le CORS autorise http://localhost:4200.`;
      case 400:
        return `Requête invalide${backendMessage}.`;
      case 401:
        return 'Session expirée ou absente : reconnectez-vous.';
      case 403:
        return `Accès refusé${backendMessage}.`;
      case 409:
        return `Conflit${backendMessage} : la ressource a été modifiée entre-temps.`;
      case 404:
        return `Ressource introuvable${backendMessage}. Le microservice est-il bien enregistré dans Eureka ?`;
      case 500:
        return `Erreur interne du serveur${backendMessage}.`;
      case 502:
      case 503:
      case 504:
        return `Service momentanément indisponible (code ${error.status}). Réessayez dans quelques secondes.`;
      default:
        return `Erreur ${error.status}${backendMessage || ' : ' + error.statusText}.`;
    }
  }
  return error instanceof Error ? error.message : 'Une erreur inattendue est survenue.';
}

/** Service injoignable ou momentanement indisponible (etat « service indisponible » de la maquette). */
export function isServiceUnavailable(error: unknown): boolean {
  return error instanceof HttpErrorResponse && [0, 502, 503, 504].includes(error.status);
}
