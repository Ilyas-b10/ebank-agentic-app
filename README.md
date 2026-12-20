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
| gateway-service | 8888 | Point d'entrée unique, CORS pour `http://localhost:4200`, vérifie le JWT |
| credit-service | 8084 | Demandes de crédit (H2 fichier) : dépôt, décision du conseiller, statistiques |
| analytics-service | 8085 | Indicateurs temps réel des opérations : Kafka Streams, REST et SSE (rôle CONSEILLER) |
| Kafka (docker) | 9092 | Topic `ebank.operations` : un `OperationEvent` par opération (mode KRaft) |
| Keycloak (docker) | 8080 | Identité OIDC : realm `ebank`, rôles CLIENT / CONSEILLER / SERVICE |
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
| `GET /customer-service/api/customers/me` | CLIENT : le client relié au compte Keycloak |
| `POST /credit-service/api/credits` | CLIENT : dépôt `{"amount":50000,"durationMonths":60}` (201, référence CR-AAAA-NNNN) |
| `GET /credit-service/api/credits/me` | CLIENT : ses propres demandes |
| `GET /credit-service/api/credits/rules` | CLIENT ou CONSEILLER : bornes de saisie (montant max, durée min/max) |
| `POST /credit-service/api/telegram/link-code` | CLIENT : code de liaison Telegram (8 caractères, usage unique, 10 min) |
| `GET` / `DELETE /credit-service/api/telegram/link` | CLIENT : état de sa liaison Telegram / déliaison |
| `POST /credit-service/api/telegram/links` | Chatbot uniquement : `/lier CODE` reçu dans le chat `chatId` |
| `GET /credit-service/api/telegram/links/{chatId}` | Chatbot uniquement : le chat est-il relié ? (`{"linked":true}`, sans donnée client) |
| `GET /credit-service/api/telegram/drafts/{chatId}` | Chatbot uniquement : brouillon en attente de confirmation (montant, durée, message d'origine) |
| `GET /credit-service/api/credits/{id}` | CLIENT (ses demandes uniquement, sinon 403) ou CONSEILLER |
| `GET /credit-service/api/credits?status=&channel=&clientId=&from=&to=` | CONSEILLER : toutes les demandes, filtrables |
| `PUT /credit-service/api/credits/{id}/decision` | CONSEILLER : `{"decision":"ACCEPTER"}` ou `{"decision":"REFUSER","reason":"..."}` (409 si déjà traitée) |
| `GET /credit-service/api/credits/stats?from=&to=` | CONSEILLER : en attente, acceptées, refusées, délai moyen dépôt → décision |
| `GET /analytics-service/api/analytics/summary?from=&to=` | CONSEILLER : opérations, débits, crédits, détail par type, série temporelle, comptes actifs (défaut 24 h, 7 jours max) |
| `GET /analytics-service/api/analytics/accounts/{accountId}?from=&to=` | CONSEILLER : fenêtres de 1 minute d'un compte (nombre, débits, crédits) |
| `GET /analytics-service/api/analytics/stream` | CONSEILLER : SSE, un événement `operation` par opération prise en compte |

## Sécurité (Keycloak, OAuth2 / JWT)

Keycloak tourne dans `docker-compose.yml` ; le realm `ebank` est importé automatiquement depuis
`keycloak/realm-ebank.json` (versionné) au premier démarrage.

| Compte de démo | Mot de passe (démo) | Rôle | Client relié (customer-service) |
|---|---|---|---|
| `client1` | `Client1-demo` | CLIENT | Mohamed (id 1) |
| `client2` | `Client2-demo` | CLIENT | Hassan (id 2) |
| `conseiller1` | `Conseiller1-demo` | CONSEILLER | — |

Clients Keycloak :

| Client | Type | Usage |
|---|---|---|
| `ebank-angular` | public, code + PKCE (S256) | Connexion du frontend |
| `ebank-demo-cli` | public, password grant | **Démo uniquement** : obtenir un jeton en curl |
| `ebank-chatbot` | confidentiel, client credentials (rôle SERVICE) | Appels MCP du chatbot |
| `ebank-service` | confidentiel, client credentials (rôle SERVICE) | Feign ebank-service → customer-service hors requête utilisateur |

- **Liaison compte ↔ client** : champ `keycloakUsername` de `Customer` (customer-service). credit-service retrouve le
  client du jeton via `GET /api/customers/me`, appelé avec le jeton de l'utilisateur. L'identité ne vient jamais du corps
  de la requête : un `clientId` envoyé par l'appelant est ignoré.
- **Droits** : la gateway exige un JWT valide ; chaque service applique les rôles (`@PreAuthorize`). Un client ne voit que
  ses demandes ; seul le conseiller voit tout, décide et consulte les statistiques. Les serveurs MCP (`/sse`, `/mcp/**`)
  sont réservés au rôle SERVICE ; celui de credit-service, ainsi que ses endpoints `/api/telegram/links*`, au seul
  compte de service du chatbot (rôle SERVICE **et** claim `azp = ebank-chatbot`).
- **Appels internes** :
  - *Feign* (ebank-service → customer-service) : propage le jeton de l'appelant ; sans jeton dans le thread courant
    (outil MCP exécuté ailleurs), utilise le jeton client credentials d'`ebank-service`.
  - *MCP* (chatbot → customer-service / ebank-service) : client credentials `ebank-chatbot`. La connexion SSE est ouverte au
    démarrage et partagée (elle n'appartient à aucun utilisateur), et les bots Telegram/Discord n'ont pas de jeton
    utilisateur. Le transport MCP WebFlux ajoute un jeton valide, renouvelé à expiration, à chaque requête.

## Variables d'environnement

| Variable | Obligatoire | Usage |
|---|---|---|
| `OPENAI_API_KEY` | oui (chatbot) | Clé de l'API Groq (compatible OpenAI) |
| `TELEGRAM_BOT_TOKEN` | non | Le bot Telegram démarre seulement si elle est définie et non vide |
| `DISCORD_BOT_TOKEN` | non | Le bot Discord démarre seulement si elle est définie et non vide (activer *Message Content Intent*) |
| `KEYCLOAK_ADMIN_PASSWORD` | oui (docker compose) | Mot de passe de la console d'administration Keycloak |
| `EBANK_CHATBOT_CLIENT_SECRET` | oui (Keycloak + chatbot) | Secret du client confidentiel `ebank-chatbot` |
| `EBANK_SERVICE_CLIENT_SECRET` | oui (Keycloak + ebank-service) | Secret du client confidentiel `ebank-service` |
| `KEYCLOAK_ISSUER_URI` | non | Par défaut `http://localhost:8080/realms/ebank` |
| `KAFKA_BOOTSTRAP_SERVERS` | non | Par défaut `localhost:9092` (ebank-service, analytics-service) |

Copier `.env.example` en `.env` (non versionné) et choisir des valeurs : `docker compose` le lit automatiquement,
et les services Spring lisent les mêmes variables dans l'environnement du shell qui les lance.

Aucun secret n'est stocké dans le dépôt. `TELEGRAM_BOT_ENABLED` / `DISCORD_BOT_ENABLED` ne sont plus utilisées.

Exemple (PowerShell) :

```powershell
$env:OPENAI_API_KEY = "gsk_..."
$env:TELEGRAM_BOT_TOKEN = "123456:ABC..."   # optionnel
$env:DISCORD_BOT_TOKEN = "MTI..."           # optionnel
# mêmes valeurs que dans .env
$env:EBANK_CHATBOT_CLIENT_SECRET = "..."
$env:EBANK_SERVICE_CLIENT_SECRET = "..."
```

## Ordre de démarrage

```bash
mvn -DskipTests install          # une fois, depuis la racine
```

0. `docker compose up -d` (Keycloak et Kafka) : attendre http://localhost:8080/realms/ebank et `ebank-kafka`
   en `healthy` dans `docker compose ps`
1. `discovery-service` : attendre http://localhost:8761
2. `config-service`
3. `customer-service`
4. `ebank-service`
5. `credit-service`
6. `ebank-chatbot-service` (après 3, 4 et 5 : le client MCP se connecte à leurs serveurs au démarrage ; le log doit
   indiquer « 3 pour le client relie »)
7. `gateway-service`
8. `analytics-service` (après Kafka : il crée le topic `ebank.operations` s'il n'existe pas)

Le chatbot obtient son jeton client credentials au démarrage : Keycloak doit être prêt avant lui.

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

Demandes de crédit :

| Rôle | Page | Contenu |
|---|---|---|
| CLIENT | `/mon-espace` | Profil et résumé de ses demandes par statut |
| CLIENT | `/mes-demandes` | Ses demandes (web et Telegram) : référence, montant, durée, canal, statut, motif de décision |
| CLIENT | `/mes-demandes/nouvelle` | Dépôt en 3 étapes : saisie (bornes lues sur le serveur), récapitulatif à confirmer, référence. Rien n'est envoyé avant la confirmation |
| CONSEILLER | `/credits` | Toutes les demandes, filtres statut / canal / client / période ; accepter (motif facultatif) ou refuser (motif obligatoire). 409 géré si un autre conseiller a déjà décidé |
| CONSEILLER | `/` | Section « Demandes de crédit » : en attente, acceptées, refusées, délai moyen, avec filtre de période (7 j, 30 j, année, tout, personnalisée). Les deux canaux sont comptés ensemble |

## Dépôt de crédit par Telegram (MCP)

**Liaison du compte.** Dans « Mon espace » (Angular), la carte Telegram génère un code à usage unique valable
10 minutes (seule son empreinte SHA-256 est stockée ; 5 essais ratés au plus par chat sur 15 minutes). Le client envoie
`/lier CODE` au bot : le **code du bot** (pas le LLM) transmet le code et le `chatId` lu dans le message Telegram à
credit-service, qui enregistre la liaison chat ↔ client (un chat par client, un client par chat).

**Accès selon le canal.**

| Situation | Réponse |
|---|---|
| Telegram, chat non relié | Invitation à lier le compte, décidée par le code : ni LLM ni outil, donc aucune donnée bancaire |
| Telegram, chat relié | Agent client : uniquement les 3 outils de dépôt, qui ne portent que sur le client relié au chat |
| Telegram, groupe | Refusé : le bot ne répond qu'en conversation privée |
| Discord | Réponse fixe, sans LLM ni outil : aucune donnée bancaire sur ce canal |
| Angular `/bot` (CONSEILLER) | Agent conseiller : outils clients et comptes, sans les outils de dépôt |

**Identité injectée par le code.** Spring AI 1.0 ne transmet pas le `ToolContext` aux outils MCP. Le chatbot décore donc
les outils de dépôt (`ToolContextInjectingCallback`) : `chatId` et `messageId` sont retirés du schéma montré au LLM, puis
injectés à l'appel depuis le `ToolContext` renseigné par le bot ; une valeur fournie par le LLM est écrasée.

**Brouillon puis confirmation, imposés par credit-service.**

| Outil MCP | Effet |
|---|---|
| `preparerDemandeCredit(montant, dureeMois)` | Valide (mêmes règles que le web) et crée un **brouillon**, qui n'est pas une demande (invisible du client, du conseiller et des statistiques). Expire au bout de 15 min |
| `confirmerDemandeCredit()` | Crée la demande (canal TELEGRAM) et renvoie la référence, **seulement** depuis un message Telegram postérieur au brouillon : le client a vu le récapitulatif et a répondu. Idempotent |
| `annulerDemandeCredit()` | Supprime le brouillon |

Un échange abandonné avant confirmation ne crée aucune demande : le brouillon expire puis est purgé.

**Ce que le code décide, et pas le LLM.** Le LLM sert seulement à comprendre le montant et la durée, puis à appeler
`preparerDemandeCredit`.

- **Récapitulatif** : si le message a produit un brouillon, le bot envoie un texte fixe construit à partir du brouillon
  (montant, durée, « Confirmez-vous cette demande ? Répondez « oui » … ou « non » … »), à la place du texte du LLM.
- **Oui / non** : si un brouillon est en attente et que le client répond clairement oui (ou non), le code appelle
  directement l'outil MCP `confirmerDemandeCredit` (ou `annulerDemandeCredit`) et envoie un accusé fixe avec la
  référence renvoyée par le serveur. Une réponse qui modifie la demande (« oui mais sur 48 mois », ou toute réponse
  contenant un chiffre) repart au LLM.
- **Hors périmètre** : le LLM répond par un marqueur, que le code remplace par un texte fixe : le bot gère
  uniquement le dépôt de demandes de crédit par Telegram.

## Suivi des demandes par Telegram (extension)

Un chat relié peut consulter le statut de **ses propres** demandes (référence, montant, durée, dépôt, canal,
statut, date et motif d'une décision) grâce à l'outil MCP `consulterMesDemandes` de credit-service.

- **Même sécurité que le dépôt.** `chatId` est injecté par le code du bot (ToolContext) et n'est jamais fourni par
  le LLM. Le client est déterminé par la liaison du chat. Un chat non relié reçoit un refus et aucune donnée.
- **Réponse en texte fixe.** Le texte est produit par credit-service et le bot l'envoie tel quel, sans
  reformulation par le LLM. Il liste les 10 demandes les plus récentes.
- **Déclenchement :**
  - la commande `/demandes` ;
  - une question claire reconnue par le code (« mes demandes », « où en est ma demande ? », « statut »…), sans
    passer par le LLM ;
  - une autre formulation : le LLM appelle l'outil, puis le code remplace sa réponse par le texte de l'outil.

## Kafka et analytics (temps réel)

1. Après chaque dépôt, retrait ou virement **validé** (après le commit de la transaction), ebank-service publie un
   `OperationEvent` JSON dans le topic `ebank.operations`, avec le compte comme clé : `eventId`, `operationId`,
   `accountId`, `customerId`, `type` (DEBIT / CREDIT), `category` (DEPOSIT / WITHDRAWAL / TRANSFER), `amount`,
   `currency`, `transferId` (commun aux deux jambes d'un virement) et `operationDate`.
   - Une opération refusée ou annulée ne publie rien.
   - L'envoi est asynchrone : si Kafka est arrêté, l'opération réussit quand même et l'échec est journalisé.
2. analytics-service (Kafka Streams) agrège les événements par compte, en fenêtres fixes de 1 minute datées par la
   date de l'opération. Pour chaque fenêtre, il calcule le nombre d'opérations et les cumuls des débits et des
   crédits, avec le détail dépôts / retraits / virements sortants / entrants.
   - Les fenêtres sont conservées 7 jours dans un store RocksDB adossé à un topic changelog.
   - Le service lit ce store pour répondre en REST et pousse un événement SSE après chaque mise à jour.
3. Le tableau de bord du conseiller affiche le panneau « Activité des comptes » : indicateurs, graphique débits et
   crédits, répartition par type, comptes les plus actifs et dernière opération.
   - Il se met à jour tout seul à chaque opération, et les soldes de « Clients et comptes » aussi.
   - Si le flux SSE est coupé, il se reconnecte automatiquement et se rafraîchit toutes les 15 s en attendant.

Les opérations de démonstration créées au démarrage d'ebank-service sont insérées directement en base et ne passent
pas par Kafka. Les indicateurs ne comptent donc que les opérations effectuées après le démarrage.

**Remise à zéro des indicateurs.**
1. Arrêter analytics-service.
2. Lancer `docker compose down kafka`, puis `docker compose up -d kafka`. Les messages Kafka sont effacés, car le
   conteneur n'a pas de volume.
3. Supprimer le dossier `data/analytics-streams` (store local) dans le répertoire de travail d'analytics-service.
4. Redémarrer analytics-service.

## Réinitialiser la base de credit-service

credit-service utilise une base H2 en fichier (`jdbc:h2:file:./data/credit-db`), relative au **répertoire de
travail** du service : `data/` à la racine du projet quand il est lancé depuis IntelliJ, `credit-service/data/`
avec `mvn spring-boot:run` depuis le module. Ces dossiers sont ignorés par git. Au démarrage sur une base vide,
les données de démo sont recréées (`credit.demo.enabled=true`) : 4 demandes rattachées à client1 et client2,
sur les deux canaux (une acceptée, une refusée, deux en attente), et la numérotation repart à `CR-AAAA-0001`.

1. Arrêter credit-service (le fichier est verrouillé tant qu'il tourne).
2. Supprimer les fichiers de la base :

   ```bash
   rm -f data/credit-db.* credit-service/data/credit-db.*
   ```

   ```powershell
   Remove-Item data\credit-db.*, credit-service\data\credit-db.* -ErrorAction SilentlyContinue
   ```

3. Redémarrer credit-service, puis vérifier (jeton `$CONSEILLER` obtenu comme dans « Tests rapides ») :

   ```bash
   curl -H "Authorization: Bearer $CONSEILLER" http://localhost:8888/credit-service/api/credits/stats
   # -> pending 2, accepted 1, refused 1
   ```

Les autres services n'ont pas à être redémarrés.

## Tests rapides

Tous les appels exigent un jeton. Avec `ebank-demo-cli` (démo uniquement) et `jq` :

```bash
KC=http://localhost:8080/realms/ebank/protocol/openid-connect/token
token() { curl -s -d grant_type=password -d client_id=ebank-demo-cli -d username=$1 -d password=$2 $KC | jq -r .access_token; }
CONSEILLER=$(token conseiller1 Conseiller1-demo)
CLIENT1=$(token client1 Client1-demo)

curl http://localhost:8888/customer-service/api/customers                                   # -> 401 (sans jeton)
curl -H "Authorization: Bearer $CONSEILLER" http://localhost:8888/customer-service/api/customers
curl -H "Authorization: Bearer $CONSEILLER" http://localhost:8888/ebank-service/api/accounts
curl -X POST http://localhost:8888/ebank-service/api/accounts -H "Authorization: Bearer $CONSEILLER" \
     -H "Content-Type: application/json" -d '{"balance":100,"type":"CURRENT_ACCOUNT","customerId":999}'   # -> 400
curl -N -H "Authorization: Bearer $CONSEILLER" \
     "http://localhost:8888/ebank-chatbot-service/api/chat/stream?query=Liste%20des%20clients&conversationId=demo"
curl -H "Authorization: Bearer $CLIENT1" http://localhost:8888/credit-service/api/credits/me
curl -H "Authorization: Bearer $CLIENT1" http://localhost:8888/credit-service/api/credits/stats      # -> 403
```
