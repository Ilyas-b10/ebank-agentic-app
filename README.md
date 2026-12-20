# ebank-agentic-app

Application bancaire en microservices (Spring Boot 3.4.5, Spring Cloud 2024.0, Spring AI 1.0.0)
avec un assistant IA agentique (MCP), des bots Telegram / Discord et un frontend Angular 22.

## Architecture

```
                         ┌───────────────────────────┐
  Angular (4200) ───────▶│  gateway-service (8888)   │  routage dynamique Eureka (lb://)
  curl / Postman         └─────────────┬─────────────┘  /<service-en-minuscules>/**
                                       │
        ┌──────────────────────────────┼───────────────────────────────┐
        ▼                              ▼                               ▼
 customer-service (8081)      ebank-service (8082)          ebank-chatbot-service (8083)
 REST /api/customers          REST /api/accounts            REST /api/chat, /api/chat/stream
 serveur MCP SSE (/sse)       serveur MCP SSE (/sse)        Spring AI + LLM Groq (API OpenAI)
        ▲                      │ OpenFeign + Resilience4j    client MCP SYNC (SSE) ──▶ 8081, 8082
        └──────────────────────┘ (circuit breaker + fallback) bots Telegram / Discord (optionnels)

 discovery-service (8761, Eureka)        config-service (9999, config-repo/ en mode native)
```

| Service | Port | Rôle |
|---|---|---|
| discovery-service | 8761 | Annuaire Eureka |
| config-service | 9999 | Configuration centralisée (`config-service/src/main/resources/config-repo`) |
| customer-service | 8081 | Clients (H2) + serveur MCP |
| ebank-service | 8082 | Comptes et opérations (H2) + serveur MCP ; appelle customer-service via OpenFeign |
| ebank-chatbot-service | 8083 | Agent IA (Spring AI, outils MCP, mémoire de conversation), bots |
| gateway-service | 8888 | Point d'entrée unique, CORS pour `http://localhost:4200` |
| ebank-frontend | 4200 | Angular 22 (standalone, signals, Bootstrap 5.3, Chart.js) |

### Routes via la gateway

| Route | Description |
|---|---|
| `GET /customer-service/api/customers` | Liste des clients |
| `GET /ebank-service/api/accounts` | Comptes enrichis avec le client (OpenFeign) et leurs opérations |
| `GET /ebank-service/api/accounts/{id}` | Détail d'un compte |
| `POST /ebank-service/api/accounts` | Création : 400 si le client n'existe pas, 503 si customer-service est indisponible |
| `GET /ebank-chatbot-service/api/chat?query=&conversationId=` | Réponse complète (JSON) |
| `GET /ebank-chatbot-service/api/chat/stream?query=&conversationId=` | Réponse en streaming (`text/plain`, chunked) |

## Variables d'environnement

| Variable | Obligatoire | Usage |
|---|---|---|
| `OPENAI_API_KEY` | oui (chatbot) | Clé de l'API Groq (compatible OpenAI) |
| `TELEGRAM_BOT_TOKEN` | non | Le bot Telegram démarre seulement si elle est définie et non vide |
| `DISCORD_BOT_TOKEN` | non | Le bot Discord démarre seulement si elle est définie et non vide (activer *Message Content Intent*) |

Aucun secret n'est stocké dans le dépôt. `TELEGRAM_BOT_ENABLED` / `DISCORD_BOT_ENABLED` ne sont plus utilisées.

Exemple (PowerShell) :

```powershell
$env:OPENAI_API_KEY = "gsk_..."
$env:TELEGRAM_BOT_TOKEN = "123456:ABC..."   # optionnel
$env:DISCORD_BOT_TOKEN = "MTI..."           # optionnel
```

## Ordre de démarrage

```bash
mvn -DskipTests install          # une fois, depuis la racine
```

1. `discovery-service` : attendre http://localhost:8761
2. `config-service`
3. `customer-service`
4. `ebank-service`
5. `ebank-chatbot-service` (après 3 et 4 : le client MCP s'y connecte au démarrage)
6. `gateway-service`

Chaque service se lance avec `mvn spring-boot:run` dans son dossier, ou depuis IntelliJ.

## Frontend Angular

```bash
cd ebank-frontend
npm install
npx ng serve           # http://localhost:4200
npx ng build           # build de production dans dist/
```

L'URL de la gateway se configure dans `ebank-frontend/src/environments/environment.ts`.

Pages : tableau de bord (statistiques et graphique), clients, comptes (filtres) et détail
avec opérations, assistant IA en streaming (suggestions, historique, conversationId gardé dans
localStorage). Thème clair / sombre, squelettes de chargement, spinner global (intercepteur HTTP).

## Tests rapides

```bash
curl http://localhost:8888/customer-service/api/customers
curl http://localhost:8888/ebank-service/api/accounts
curl -X POST http://localhost:8888/ebank-service/api/accounts -H "Content-Type: application/json" \
     -d '{"balance":100,"type":"CURRENT_ACCOUNT","customerId":999}'      # -> 400
curl -N "http://localhost:8888/ebank-chatbot-service/api/chat/stream?query=Liste%20des%20clients&conversationId=demo"
```
