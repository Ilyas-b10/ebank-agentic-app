# ebank-agentic-app

Application bancaire en microservices : Spring Boot 3.4.5, Spring Cloud 2024.0, Spring AI 1.0.0 (MCP), Keycloak,
Kafka (Kafka Streams) et un frontend Angular 22. Un client dépose une demande de crédit depuis le **web** ou depuis
**Telegram**, où un agent IA appelle des outils **MCP**. Le conseiller les traite et suit l'activité des comptes
en temps réel. Un job **Spring Batch** produit chaque mois le relevé de chaque compte.

## Sommaire

1. [Prérequis](#prérequis)
2. [Architecture](#architecture)
3. [Installation et démarrage](#installation-et-démarrage)
4. [Comptes de démo](#comptes-de-démo)
5. [Scénarios de démonstration](#scénarios-de-démonstration)
6. [Sécurité](#sécurité-keycloak-oauth2--jwt)
7. [Routes de l'API](#routes-via-la-gateway)
8. [Frontend Angular](#frontend-angular)
9. [Espace client : comptes, virements, relevé, simulateur, assistant](#espace-client--comptes-virements-relevé-simulateur-assistant)
10. [Dépôt et suivi par Telegram (MCP)](#dépôt-de-crédit-par-telegram-mcp)
11. [Relevés mensuels (Spring Batch)](#relevés-mensuels-spring-batch)
12. [Kafka et analytics](#kafka-et-analytics-temps-réel)
13. [Remise à zéro des données](#remise-à-zéro-des-données)
14. [Tests](#tests)

## Prérequis

| Outil | Version | Usage |
|---|---|---|
| Docker Desktop (Docker Compose v2) | 24+ | Keycloak et Kafka (`docker-compose.yml`) |
| Java (JDK) | 21+ | Microservices Spring Boot |
| Maven | 3.9+ | Build (ou le Maven fourni avec IntelliJ) |
| Node.js et npm | 20+ | Frontend Angular 22 |
| Clé d'API Groq | — | LLM du chatbot (API compatible OpenAI), variable `OPENAI_API_KEY` |
| Bot Telegram (facultatif) | — | Jeton de [@BotFather](https://t.me/BotFather), variable `TELEGRAM_BOT_TOKEN` |

Ports utilisés : 4200 (Angular), 8080 (Keycloak), 8081 à 8086 (services), 8761 (Eureka), 8888 (gateway),
9092 (Kafka), 9999 (config).

## Architecture

![Architecture](docs/architecture.png)

Source du schéma : [`docs/architecture.mmd`](docs/architecture.mmd). Le même schéma en Mermaid (affiché par GitHub)
se trouve ci-dessous.

```mermaid
flowchart TB
    subgraph USERS[" "]
        direction LR
        CW(["Client · navigateur"])
        CO(["Conseiller · navigateur"])
        CT(["Client · Telegram"])
    end

    subgraph FRONT["Entrées"]
        direction LR
        ANG["<b>Angular 4200</b><br/>OIDC code + PKCE<br/>intercepteur Bearer, guards par rôle"]
        BOT["<b>ebank-chatbot-service 8083</b><br/>bot Telegram : liaison et routage par le code<br/>agent client LLM + client MCP<br/>chatId injecté (ToolContext), jamais par le LLM"]
    end

    KC["<b>Keycloak 8080</b> · realm ebank<br/>rôles CLIENT · CONSEILLER · SERVICE<br/>ebank-angular (PKCE)<br/>ebank-chatbot, ebank-service, credit-service,<br/>statement-service (client credentials)"]

    GW["<b>gateway-service 8888</b><br/>vérifie le JWT · routes Eureka /service/**"]

    subgraph SERVICES["Microservices (resource servers JWT, @PreAuthorize)"]
        direction LR
        CR["<b>credit-service 8084</b><br/>REST /api/credits : dépôt, décision, stats<br/>serveur MCP : preparer → confirmer,<br/>annuler, consulterMesDemandes, consulterMesReleves<br/>H2 : demandes, brouillons, liaisons"]
        EB["<b>ebank-service 8082</b><br/>comptes et opérations"]
        CUS["<b>customer-service 8081</b><br/>clients"]
        ST["<b>statement-service 8086</b><br/>Spring Batch : relevés mensuels<br/>planifié le 1er du mois · PDF<br/>H2 : relevés, historique du job"]
        AN["<b>analytics-service 8085</b><br/>Kafka Streams, fenêtres 1 min<br/>REST + SSE"]
    end

    K[["<b>Kafka 9092</b> (KRaft)<br/>topic ebank.operations"]]
    INF["discovery-service 8761 · config-service 9999"]

    CW == "① dépôt web" ==> ANG
    CO --> ANG
    CT == "② /lier CODE, dépôt, /demandes, /releves" ==> BOT

    ANG -. "connexion" .-> KC
    BOT -. "client credentials" .-> KC

    ANG == "JWT" ==> GW
    GW == "canal ANGULAR" ==> CR
    GW --> EB
    GW --> CUS
    GW --> AN
    GW -- "relevés, lancement du job" --> ST
    BOT == "MCP / SSE · SERVICE + azp ebank-chatbot<br/>canal TELEGRAM" ==> CR

    EB -- "Feign" --> CUS
    CR -- "consultation REST des relevés" --> ST
    ST -- "lecture des opérations du mois" --> EB
    EB == "OperationEvent après commit" ==> K
    K ==> AN
    AN -. "SSE : tableau de bord en direct" .-> GW

    classDef idp fill:#fef3c7,stroke:#d97706,color:#78350f
    classDef svc fill:#ecfdf5,stroke:#059669,color:#064e3b
    classDef bus fill:#ede9fe,stroke:#7c3aed,color:#3b0764
    classDef ui fill:#dbeafe,stroke:#2563eb,color:#1e3a8a
    classDef infra fill:#f1f5f9,stroke:#94a3b8,color:#334155
    class KC idp
    class CR,EB,CUS,AN,ST,GW svc
    class K bus
    class ANG,BOT ui
    class INF infra
    style USERS fill:none,stroke:none
```

Les deux parcours de dépôt aboutissent au même service et aux mêmes règles de validation :

- **① Web (canal ANGULAR).**
  1. Le client se connecte avec Keycloak (code + PKCE).
  2. Angular appelle la gateway avec son JWT.
  3. credit-service identifie le client à partir du jeton.
- **② Telegram (canal TELEGRAM).**
  1. Le client relie son chat depuis son espace web.
  2. Le bot reçoit ses messages, et le **code** du bot décide du routage.
  3. L'agent LLM appelle les outils MCP de credit-service avec un jeton *client credentials* (rôle SERVICE,
     `azp = ebank-chatbot`).
  4. Le `chatId` est injecté par le code et le client est déterminé par la liaison du chat, jamais par le LLM.

| Service | Port | Rôle |
|---|---|---|
| discovery-service | 8761 | Annuaire Eureka |
| config-service | 9999 | Configuration centralisée (`config-service/src/main/resources/config-repo`) |
| customer-service | 8081 | Clients (H2) et serveur MCP |
| ebank-service | 8082 | Comptes et opérations (H2), serveur MCP ; publie un `OperationEvent` dans Kafka après chaque opération |
| ebank-chatbot-service | 8083 | Agent IA (Spring AI, outils MCP, mémoire), bots Telegram et Discord |
| credit-service | 8084 | Demandes de crédit (H2 fichier) : dépôt, décision, statistiques, liaison Telegram, serveur MCP |
| analytics-service | 8085 | Kafka Streams : opérations par compte et par fenêtre de 1 minute, REST et SSE |
| statement-service | 8086 | Spring Batch : relevés mensuels (H2 fichier), planification, consultation et PDF |
| gateway-service | 8888 | Point d'entrée unique, CORS `http://localhost:4200`, vérifie le JWT |
| Keycloak (docker) | 8080 | Identité OIDC : realm `ebank`, rôles CLIENT / CONSEILLER / SERVICE |
| Kafka (docker) | 9092 | Mode KRaft, topic `ebank.operations` |
| ebank-frontend | 4200 | Angular 22 (standalone, signals, Bootstrap 5.3, Chart.js) |

## Installation et démarrage

### 1. Secrets (variables d'environnement)

| Variable | Obligatoire | Usage |
|---|---|---|
| `OPENAI_API_KEY` | oui (chatbot) | Clé de l'API Groq (compatible OpenAI) |
| `TELEGRAM_BOT_TOKEN` | non | Le bot Telegram démarre seulement si elle est définie et non vide |
| `DISCORD_BOT_TOKEN` | non | Le bot Discord démarre seulement si elle est définie et non vide (activer *Message Content Intent*) |
| `KEYCLOAK_ADMIN_PASSWORD` | oui (docker compose) | Mot de passe de la console d'administration Keycloak |
| `EBANK_CHATBOT_CLIENT_SECRET` | oui (Keycloak + chatbot) | Secret du client confidentiel `ebank-chatbot` |
| `EBANK_SERVICE_CLIENT_SECRET` | oui (Keycloak + ebank-service) | Secret du client confidentiel `ebank-service` |
| `EBANK_STATEMENT_CLIENT_SECRET` | oui (Keycloak + statement-service) | Secret du client confidentiel `statement-service` |
| `EBANK_CREDIT_CLIENT_SECRET` | oui (Keycloak + credit-service) | Secret du client confidentiel `credit-service` (consultation des relevés) |
| `KEYCLOAK_ISSUER_URI` | non | Par défaut `http://localhost:8080/realms/ebank` |
| `KAFKA_BOOTSTRAP_SERVERS` | non | Par défaut `localhost:9092` (ebank-service, analytics-service) |

Copier `.env.example` en `.env` (non versionné) et choisir des valeurs : `docker compose` le lit automatiquement,
et les services Spring lisent les mêmes variables dans l'environnement du shell qui les lance. credit-service et
statement-service lisent aussi directement le fichier `.env` de la racine.

Aucun secret n'est stocké dans le dépôt. `TELEGRAM_BOT_ENABLED` / `DISCORD_BOT_ENABLED` ne sont plus utilisées.

Exemple (PowerShell) :

```powershell
$env:OPENAI_API_KEY = "gsk_..."
$env:TELEGRAM_BOT_TOKEN = "123456:ABC..."   # optionnel
$env:DISCORD_BOT_TOKEN = "MTI..."           # optionnel
# mêmes valeurs que dans .env
$env:EBANK_CHATBOT_CLIENT_SECRET = "..."
$env:EBANK_SERVICE_CLIENT_SECRET = "..."
$env:EBANK_STATEMENT_CLIENT_SECRET = "..."
$env:EBANK_CREDIT_CLIENT_SECRET = "..."
```

### 2. Infrastructure Docker

```bash
docker compose up -d          # Keycloak (realm ebank importé au premier démarrage) et Kafka
docker compose ps             # attendre ebank-kafka "healthy" et http://localhost:8080/realms/ebank
```

Si Keycloak tournait déjà avec une version antérieure du projet, les clients `statement-service` et `credit-service`
manquent dans son realm : voir [Remise à zéro, Keycloak](#keycloak).

### 3. Build

```bash
mvn -DskipTests install                 # depuis la racine, une fois
cd ebank-frontend && npm install        # une fois
```

### 4. Ordre de démarrage

Chaque service se lance avec `mvn spring-boot:run` dans son dossier, ou depuis IntelliJ, avec les variables
d'environnement ci-dessus.

0. `docker compose up -d` (Keycloak et Kafka)
1. `discovery-service` : attendre http://localhost:8761
2. `config-service`
3. `customer-service`
4. `ebank-service`
5. `credit-service`
6. `ebank-chatbot-service`, après 3, 4 et 5 : son client MCP se connecte à leurs serveurs au démarrage, et le log
   doit indiquer « Outils MCP : … 5 pour le client relie ». Keycloak doit être prêt, car le chatbot obtient son jeton
   *client credentials* au démarrage.
7. `gateway-service`
8. `analytics-service`, après Kafka : il crée le topic `ebank.operations` s'il n'existe pas.
9. `statement-service`, après `ebank-service` (il y lit les opérations). Attendre environ une minute avant de demander
   ses relevés à un assistant : les autres services le découvrent dans Eureka avec un léger délai.
10. Frontend : `cd ebank-frontend && npx ng serve`, puis http://localhost:4200

## Comptes de démo

Mots de passe de **démonstration**, définis dans le realm versionné `keycloak/realm-ebank.json` :

| Compte | Mot de passe | Rôle | Client relié (customer-service) |
|---|---|---|---|
| `client1` | `Client1-demo` | CLIENT | Mohamed (id 1) |
| `client2` | `Client2-demo` | CLIENT | Hassan (id 2) |
| `conseiller1` | `Conseiller1-demo` | CONSEILLER | — |

Console d'administration Keycloak : http://localhost:8080/admin, avec `KEYCLOAK_ADMIN` et
`KEYCLOAK_ADMIN_PASSWORD` du `.env`.

## Scénarios de démonstration

Préparation : tous les services tournent. Ouvre deux fenêtres de navigateur, dont une en navigation privée, pour
être connecté à la fois en client et en conseiller. Sur le téléphone, ouvre une conversation **privée** avec le
bot Telegram.

### Scénario 1 : le même client dépose une demande depuis Angular et une depuis Telegram

**Dépôt web**
1. Connecte-toi en `client1` / `Client1-demo`, puis ouvre **Mes demandes** et **Nouvelle demande**.
2. Saisis 50 000 MAD sur 48 mois, puis clique sur **Vérifier ma demande**. Un récapitulatif s'affiche : rien n'est encore
   envoyé.
3. Clique sur **Confirmer et envoyer**. La référence `CR-AAAA-NNNN` s'affiche.

**Liaison Telegram** (une seule fois)
1. Dans **Mon espace**, carte Telegram, clique sur **Générer un code**. Le code est valable 10 minutes et ne sert
   qu'une fois.
2. Envoie au bot `/lier CODE`. Il répond « Compte relié avec succès… ». Le badge de la carte passe à « Relié »
   (bouton « J'ai envoyé le code »).

**Dépôt Telegram**
1. Envoie `Je voudrais un crédit de 80000 dirhams`. Le bot demande la durée.
2. Envoie `sur 5 ans`. Le bot affiche un récapitulatif fixe (« Récapitulatif de votre demande de crédit (pas
   encore enregistrée) : 80 000,00 MAD, 60 mois (5 ans)… Répondez « oui »… ou « non »… »).
3. Envoie `oui`. Le bot répond « Votre demande de crédit est enregistrée. Référence : CR-AAAA-NNNN… ».

Dans **Mes demandes**, après actualisation, les deux demandes apparaissent, avec les canaux **Web** et **Telegram**.

### Scénario 2 : le conseiller voit les deux, traite celle de Telegram, et les écrans se mettent à jour

1. Connecte-toi en `conseiller1` / `Conseiller1-demo`. Sur le **Tableau de bord**, la section « Demandes de
   crédit » compte les deux canaux ensemble. Note le nombre « En attente ».
2. Ouvre **Crédits**. Les deux demandes de Mohamed sont visibles ; filtre sur **Canal : Telegram** si besoin.
3. Sur la demande Telegram, clique sur **Refuser**, saisis un motif obligatoire (par exemple « Taux d'endettement
   trop élevé ») et valide. Tu peux aussi cliquer sur **Accepter** : un motif est demandé dans les deux cas. Une seconde décision est
   impossible : le serveur renvoie 409.
4. Reviens au **Tableau de bord** : « En attente » baisse de 1 et « Refusées » (ou « Acceptées ») augmente de 1.
5. Côté client, **Mes demandes** (après actualisation) affiche le nouveau statut et le motif. Sur Telegram,
   `/demandes` affiche le même statut (scénario 5).

Les indicateurs de crédit sont relus à chaque affichage de la page. La partie « Activité des comptes » du tableau
de bord, alimentée par Kafka, se met à jour en direct (voir [Kafka et analytics](#kafka-et-analytics-temps-réel)).

### Scénario 3 : l'API refuse (403) qu'un autre client voie la demande, et qu'un client accède au tableau de bord ou décide

Preuve automatique : `bash scripts/demo-curl.sh 3` (9 contrôles). Le script dépose une demande de test pour
client1, puis la fait refuser par le conseiller pour laisser les indicateurs propres. Commandes équivalentes, à
lancer à la main :

```bash
KC=http://localhost:8080/realms/ebank/protocol/openid-connect/token
GW=http://localhost:8888/credit-service/api/credits
token() { curl -s $KC -d grant_type=password -d client_id=ebank-demo-cli -d username=$1 -d password=$2 \
          | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'; }
C1=$(token client1 Client1-demo); C2=$(token client2 Client2-demo)

# client1 depose une demande et note son id
curl -s -X POST $GW -H "Authorization: Bearer $C1" -H 'Content-Type: application/json' \
     -d '{"amount":42000,"durationMonths":24}'                  # -> {"id":12,"reference":"CR-2026-0012",...}
ID=12

curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $C2" $GW/$ID          # 403 : autre client
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $C2" $GW              # 403 : liste de toutes les demandes
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $C1" $GW/stats        # 403 : tableau de bord
curl -s -o /dev/null -w '%{http_code}\n' -X PUT -H "Authorization: Bearer $C1" \
     -H 'Content-Type: application/json' -d '{"decision":"ACCEPTER"}' $GW/$ID/decision    # 403 : décision
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $C1" \
     http://localhost:8888/analytics-service/api/analytics/summary                     # 403 : activité des comptes
curl -s -o /dev/null -w '%{http_code}\n' $GW/$ID                                         # 401 : sans jeton
```

### Scénario 4 : un dépôt Telegram interrompu avant confirmation ne crée aucune demande

**Sur Telegram**
1. Envoie `Un autre crédit de 30000 MAD sur 24 mois`. Le bot affiche le récapitulatif et attend la confirmation.
2. N'envoie pas « oui » : réponds `Non, finalement j'abandonne` (le brouillon est supprimé) ou ne réponds plus (le
   brouillon expire au bout de 15 minutes).
3. Dans **Mes demandes** côté client et **Crédits** côté conseiller, aucune nouvelle demande n'apparaît.

**Preuve curl** : `bash scripts/demo-curl.sh 4` (9 contrôles). Le script joue le rôle du chatbot : jeton *client
credentials* `ebank-chatbot`, dont le secret est lu dans `.env` sans être affiché, et vraie session MCP en SSE.
Il enchaîne les étapes suivantes :
1. Il relie un chat de test à client2.
2. Il appelle `preparerDemandeCredit`. Le brouillon existe (`GET /api/telegram/drafts/{chatId}` renvoie
   `pending: true`), mais **aucune demande** n'est créée : le nombre de demandes de client2 et le total du
   conseiller ne changent pas.
3. Il interrompt l'échange avec `annulerDemandeCredit`. Une confirmation tardive est alors **refusée**.
4. Il vérifie que les chiffres sont toujours inchangés, puis délie le chat.

Le script délie à la fin le chat Telegram de client2 : il faudra relier ce compte de nouveau si tu l'utilises sur
un téléphone. Les commandes clés (le script complet gère la session SSE) :

```bash
BOT=$(curl -s $KC -d grant_type=client_credentials -d client_id=ebank-chatbot \
      --data-urlencode "client_secret=$EBANK_CHATBOT_CLIENT_SECRET" | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p')
curl -sN http://localhost:8084/sse -H "Authorization: Bearer $BOT" > sse.txt &      # session MCP
EP=$(grep -m1 '^data:' sse.txt | sed 's/^data://')                                  # /mcp/message?sessionId=...
# (initialize et notifications/initialized : voir scripts/demo-curl.sh)
curl -s -X POST "http://localhost:8084$EP" -H "Authorization: Bearer $BOT" -H 'Content-Type: application/json' \
     -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"preparerDemandeCredit",
          "arguments":{"chatId":990000004,"messageId":1,"montant":45000,"dureeMois":36}}}'
grep '"id":2' sse.txt                                                                # BROUILLON PRET (non enregistre)
curl -s http://localhost:8888/credit-service/api/credits/me -H "Authorization: Bearer $C2"   # aucune nouvelle demande
```

### Scénario 5 : l'extension, suivi des demandes par Telegram

1. Sur Telegram (compte relié), envoie `/demandes`, `Où en est ma demande ?` ou `Mes demandes`.
2. Le bot répond par un texte fixe produit par credit-service : pour chacune de **tes** demandes, la référence, le
   montant, la durée, la date et le canal de dépôt, le statut, et le motif de la décision.
3. Les demandes d'un autre client n'apparaissent jamais. Un chat non relié reçoit seulement l'invitation à se lier.

**Bonus temps réel (phase 5)**
1. Connecte-toi en conseiller sur le **Tableau de bord**, section « Activité des comptes » : le badge indique
   « En direct ».
2. Effectue une opération sur un compte, par exemple en demandant à l'**Assistant IA** « Fais un dépôt de 500 MAD
   sur le compte <id> », ou en curl (`POST /ebank-service/api/accounts/credit` avec `{"accountId":"…","amount":500}`).
3. Sans recharger la page, les indicateurs, le graphique, le bandeau « dernière opération » et les soldes se
   mettent à jour.

### Scénario 6 : les relevés mensuels (Spring Batch), et une relance sans doublon

1. En `conseiller1`, ouvre **Comptes**, puis **Relevés mensuels**. Le mois précédent est proposé : clique sur
   **Générer les relevés**. Le résultat affiche « 7 relevés créés » : les 8 comptes de démo, moins un compte sans
   opération ce mois-là.
2. En `client1`, ouvre **Comptes**, puis **Mes relevés**. Ouvre un relevé et vérifie que solde d'ouverture + crédits −
   débits = solde de clôture, puis clique sur **Télécharger le PDF**.
3. Reviens en conseiller et relance **le même mois** : « 0 relevé créé, 7 relevés existaient déjà ». La liste du client
   n'a pas changé.
4. Sur Telegram (compte relié), envoie `/releves`.

**Preuve curl** : `bash scripts/demo-curl.sh 6` (11 contrôles : droits, montants, PDF, relance, outil MCP). Un autre mois
se choisit avec `bash scripts/demo-curl.sh 6 AAAA-MM` ; les données de démo couvrent les trois mois précédents.

## Sécurité (Keycloak, OAuth2 / JWT)

Keycloak tourne dans `docker-compose.yml`. Le realm `ebank` est importé automatiquement depuis
`keycloak/realm-ebank.json` (versionné) au premier démarrage. Les comptes de démo sont listés plus haut.

Clients Keycloak :

| Client | Type | Usage |
|---|---|---|
| `ebank-angular` | public, code + PKCE (S256) | Connexion du frontend |
| `ebank-demo-cli` | public, password grant | **Démo uniquement** : obtenir un jeton en curl |
| `ebank-chatbot` | confidentiel, client credentials (rôle SERVICE) | Appels MCP du chatbot |
| `ebank-service` | confidentiel, client credentials (rôle SERVICE) | Feign ebank-service → customer-service hors requête utilisateur |
| `statement-service` | confidentiel, client credentials (rôle SERVICE) | Lecture des opérations du mois dans ebank-service par le job |
| `credit-service` | confidentiel, client credentials (rôle SERVICE) | Consultation des relevés d'un client par l'outil MCP |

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

## Routes via la gateway

| Route | Description |
|---|---|
| `GET /customer-service/api/customers` | Liste des clients |
| `GET /ebank-service/api/accounts` | Comptes enrichis avec le client (OpenFeign) et leurs opérations |
| `GET /ebank-service/api/accounts/{id}` | Détail d'un compte |
| `POST /ebank-service/api/accounts` | Création : 400 si le client n'existe pas, 503 si customer-service est indisponible |
| `GET /ebank-chatbot-service/api/chat?query=&conversationId=` | Réponse complète (JSON). CONSEILLER : agent conseiller ; CLIENT : assistant de l'espace client |
| `POST /ebank-chatbot-service/api/chat` | Idem en POST `{"query":"...","conversationId":"..."}`. Pour un CLIENT, la réponse ajoute `pendingDraft` (brouillon à confirmer) et `createdReference` |
| `DELETE /ebank-chatbot-service/api/chat?conversationId=` | CLIENT : oublie une conversation de son assistant |
| `GET /ebank-chatbot-service/api/chat/stream?query=&conversationId=` | CONSEILLER : réponse en streaming (`text/plain`, chunked) |
| `GET /ebank-service/api/accounts/me` | CLIENT : ses comptes et le solde total (MAD) |
| `GET /ebank-service/api/accounts/me/{id}?type=CREDIT\|DEBIT` | CLIENT : un de ses comptes avec ses opérations (404 si le compte n'est pas à lui) |
| `POST /ebank-service/api/accounts/me/transfer` | CLIENT : virement entre ses comptes `{"sourceAccountId","destinationAccountId","amount","description"}` (400 solde insuffisant, 404 compte d'un autre) |
| `GET /ebank-service/api/accounts/me/{id}/statement?from=&to=` | CLIENT : relevé CSV (dates `AAAA-MM-JJ` facultatives, bornes incluses) |
| `GET /credit-service/api/credits/simulation?amount=&durationMonths=` | CLIENT ou CONSEILLER : mensualité, coût total, taux indicatif (mêmes bornes que le dépôt) |
| `GET /credit-service/api/credits/drafts/me` | CLIENT : brouillon de l'assistant web en attente de confirmation |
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
| `PUT /credit-service/api/credits/{id}/decision` | CONSEILLER : `{"decision":"ACCEPTER"\|"REFUSER","reason":"..."}` (400 sans motif, 409 si déjà traitée) |
| `GET /credit-service/api/credits/stats?from=&to=` | CONSEILLER : en attente, acceptées, refusées, délai moyen dépôt → décision |
| `GET /analytics-service/api/analytics/summary?from=&to=` | CONSEILLER : opérations, débits, crédits, détail par type, série temporelle, comptes actifs (défaut 24 h, 7 jours max) |
| `GET /analytics-service/api/analytics/accounts/{accountId}?from=&to=` | CONSEILLER : fenêtres de 1 minute d'un compte (nombre, débits, crédits) |
| `GET /analytics-service/api/analytics/stream` | CONSEILLER : SSE, un événement `operation` par opération prise en compte |
| `GET /statement-service/api/statements/me` | CLIENT : ses relevés mensuels, du plus récent au plus ancien |
| `GET /statement-service/api/statements/me/{id}` | CLIENT : un de ses relevés avec ses opérations (404 si le relevé n'est pas à lui) |
| `GET /statement-service/api/statements/me/{id}/pdf` | CLIENT : le même relevé en PDF |
| `POST /statement-service/api/statements/runs?month=AAAA-MM` | CONSEILLER : lance le job pour un mois terminé (400 mois en cours ou futur, 409 job déjà en cours) |
| `GET /statement-service/api/statements/runs` | CONSEILLER : dernières exécutions du job |
| `GET /statement-service/api/statements/customers/{customerId}` | credit-service uniquement : relevés d'un client, pour l'outil MCP |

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
| CLIENT | `/mes-comptes` | Solde total, ses comptes, historique filtrable (dépôts / retraits) et relevé CSV par dates |
| CLIENT | `/mes-comptes/virement` | Virement entre ses comptes : saisie, récapitulatif à confirmer, nouveaux soldes |
| CLIENT | `/mes-comptes/releves` | Ses relevés mensuels : soldes, totaux, opérations et téléchargement PDF |
| CLIENT | `/simulateur` | Simulateur de crédit (mensualité, coût total) ; « Déposer cette demande » pré-remplit le dépôt |
| CLIENT | `/assistant` | Assistant IA de l'espace client : comptes, opérations, demandes, dépôt avec boutons Confirmer / Annuler |
| CLIENT | `/mes-demandes` | Ses demandes (web et Telegram) : référence, montant, durée, canal, statut, motif de décision |
| CLIENT | `/mes-demandes/nouvelle` | Dépôt en 3 étapes : saisie (bornes lues sur le serveur), récapitulatif à confirmer, référence. Rien n'est envoyé avant la confirmation |
| CONSEILLER | `/credits` | Toutes les demandes, filtres statut / canal / client / période ; accepter ou refuser, toujours avec un motif. 409 géré si un autre conseiller a déjà décidé |
| CONSEILLER | `/accounts/releves` | Relevés mensuels : lancement du job pour un mois terminé, résultat (créés / déjà existants) et historique |
| CONSEILLER | `/` | Section « Demandes de crédit » : en attente, acceptées, refusées, délai moyen, avec filtre de période (7 j, 30 j, année, tout, personnalisée). Les deux canaux sont comptés ensemble |

## Espace client : comptes, virements, relevé, simulateur, assistant

Toutes ces fonctions sont réservées au rôle CLIENT. **Le client est toujours celui du jeton** : aucune API ne
prend d'identifiant client en paramètre. ebank-service retrouve le client par `GET /api/customers/me` (customer-service,
avec le jeton de l'utilisateur) ; un compte qui n'appartient pas au client répond **404**, comme un compte inexistant.

- **Mes comptes** : solde total des comptes en MAD, cartes des comptes, historique du compte choisi avec un filtre
  Toutes / Dépôts / Retraits.
- **Virement entre ses comptes** : les deux comptes doivent être au client, différents, de même devise, montant
  positif (2 décimales au plus) et solde suffisant. Les deux comptes sont verrouillés (`PESSIMISTIC_WRITE`, toujours
  dans le même ordre) puis débit et crédit sont écrits dans la même transaction. L'écran demande une confirmation.
- **Relevé CSV** : export filtrable par dates (fuseau `ebank.statement.zone`, défaut Africa/Casablanca), compatible
  Excel (UTF-8 avec BOM, séparateur `;`, virgule décimale), colonnes Date, Type, Libellé, Débit, Crédit, Solde.
  Les cellules commençant par `=`, `+`, `-` ou `@` sont neutralisées (injection de formules).
- **Simulateur de crédit** : mensualités constantes au taux indicatif `credit.simulation.annual-rate` (5,5 %), mêmes
  bornes que le dépôt (`GET /api/credits/rules` : 5 000 000 MAD au plus, 6 à 360 mois). Le bouton « Déposer cette
  demande » ouvre le dépôt existant pré-rempli : le récapitulatif et la confirmation restent obligatoires.
- **Assistant IA client** (`/assistant`) : `/api/chat` est ouvert au rôle CLIENT, qui obtient un agent distinct de
  celui du conseiller (lui inchangé, streaming compris). Ses outils ne voient que les données du client connecté :
  - `mesComptes`, `mesOperations` : outils locaux du chatbot qui appellent `/api/accounts/me` d'ebank-service
    **avec le jeton de l'utilisateur** (jamais avec le compte de service) ;
  - `consulterMesDemandes`, `preparerDemandeCredit`, `confirmerDemandeCredit`, `annulerDemandeCredit` : les mêmes
    outils MCP que Telegram. Ils acceptent désormais une **identité web** : le chatbot injecte le jeton de l'utilisateur
    dans un paramètre caché au LLM (`accessToken`, comme `chatId` pour Telegram), credit-service vérifie sa signature,
    son expiration et le rôle CLIENT, puis retrouve le client. Un appel ne peut porter qu'une identité (Telegram ou web) ;
    le parcours Telegram est inchangé. Les brouillons web sont stockés à part (table `credit_web_draft`, un par client).
  - Comme sur Telegram, le récapitulatif, la question de confirmation et l'accusé avec la référence sont produits par
    le code ; « oui » / « non » (ou les boutons Confirmer / Annuler) sont traités sans le LLM, et credit-service refuse
    une confirmation venant du même message que le brouillon. La mémoire de conversation est cloisonnée par compte
    Keycloak, et un conseiller ne peut pas reprendre une conversation client.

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

## Relevés mensuels (Spring Batch)

statement-service produit **un relevé par compte et par mois**, pour chaque compte ayant au moins une opération dans le
mois : opérations, soldes d'ouverture et de clôture, totaux des débits et des crédits. Il a sa propre base
(`data/statement-db`).

| Étape | Classe | Rôle |
|---|---|---|
| ItemReader | `ActivityItemReader` | Lit page par page, dans ebank-service (`GET /api/monthly-activity`, rôle SERVICE), les comptes actifs et leurs opérations pour le paramètre `month` |
| ItemProcessor | `StatementItemProcessor` | Calcule les totaux et les soldes |
| ItemWriter | `StatementItemWriter` | Enregistre les relevés, sans doublon |

- **Unicité** : une contrainte en base porte sur (compte, mois). Une relance laisse les relevés existants intacts et
  les compte comme « déjà existants ». Un relevé émis est définitif.
- **Lancement** : automatique le 1er de chaque mois à 2 h (`statement.schedule.cron`, fuseau `statement.zone`) pour
  le mois précédent, ou par le conseiller pour un mois terminé. Un seul job tourne à la fois.
- **Telegram** : `/releves`, « mes relevés », ou une phrase avec un mois (« mon relevé de novembre »). L'outil MCP
  `consulterMesReleves` de credit-service interroge statement-service en REST ; le client vient de la liaison du chat, et
  le texte est envoyé tel quel.
- **Données de démo** : ebank-service crée des opérations fictives sur les trois mois précédents, avec des numéros de
  compte stables d'un démarrage à l'autre, pour que les relevés enregistrés restent rattachés aux mêmes comptes.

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

## Remise à zéro des données

### Demandes de crédit (credit-service)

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

### Relevés mensuels (statement-service)

Pour rejouer la première génération : arrêter statement-service, supprimer sa base, puis le redémarrer.

```bash
rm -f data/statement-db.* statement-service/data/statement-db.*
```

```powershell
Remove-Item data\statement-db.*, statement-service\data\statement-db.* -ErrorAction SilentlyContinue
```

### Comptes et clients (ebank-service, customer-service)

Leurs bases H2 sont **en mémoire**. Il suffit de redémarrer le service pour retrouver les données de démo : 4 clients,
8 comptes et leurs opérations initiales. Redémarre customer-service avant ebank-service.

### Indicateurs temps réel (Kafka, analytics-service)

1. Arrêter analytics-service.
2. Lancer `docker compose rm -sf kafka`, puis `docker compose up -d kafka`. Les messages sont effacés, car le
   conteneur n'a pas de volume.
3. Supprimer le dossier `data/analytics-streams` (store local d'analytics-service, dans son répertoire de travail).
4. Redémarrer analytics-service. Il recrée le topic, et les indicateurs repartent de zéro.

### Liaisons Telegram

Dans **Mon espace**, le bouton **Délier** supprime la liaison du client. La suppression de la base de credit-service
efface aussi toutes les liaisons.

### Keycloak

Le realm n'est importé que s'il n'existe pas encore. Pour repartir du fichier versionné :
`docker compose rm -sf keycloak`, puis `docker compose up -d keycloak`. Les comptes ajoutés à la main dans la console sont
alors perdus.

## Tests

```bash
mvn test                                   # tous les modules : unitaires, sécurité (401/403), intégration
cd ebank-frontend && npx ng build          # compilation du frontend
bash scripts/demo-curl.sh                  # scénarios 3, 4 et 6 contre les services démarrés
```

Points couverts par les tests automatiques :
- règles de crédit et décisions (409, motif obligatoire) ;
- droits par rôle sur chaque API (401/403) ;
- liaison Telegram (code à usage unique, expiration, essais limités) ;
- brouillon et confirmation depuis un message ultérieur ;
- routage du bot, décidé par le code ;
- suivi des demandes, limité au client relié ;
- job des relevés : montants, relance sans doublon, reprise après une panne, mois sans opération, PDF ;
- intégrité des soldes : dépôts et virements simultanés, montants invalides, devises différentes ;
- publication Kafka après commit (broker embarqué) ;
- topologie Kafka Streams (TopologyTestDriver) ;
- chaîne Kafka → analytics → REST et SSE (broker embarqué) ;
- espace client : comptes limités au client du jeton (404 sinon), virement (solde, propriété, verrous), relevé CSV,
  simulateur (formule et bornes) ;
- assistant client : identité web des outils MCP (jeton vérifié, une seule identité par appel, brouillon puis
  confirmation), outils comptes, dispatch CLIENT / CONSEILLER de `/api/chat`.

Appels manuels utiles (jeton obtenu avec `ebank-demo-cli`, **démo uniquement**) :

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
curl -H "Authorization: Bearer $CLIENT1" http://localhost:8888/ebank-service/api/accounts/me
curl -H "Authorization: Bearer $CLIENT1" "http://localhost:8888/credit-service/api/credits/simulation?amount=100000&durationMonths=60"
curl -X POST http://localhost:8888/ebank-chatbot-service/api/chat -H "Authorization: Bearer $CLIENT1" \
     -H "Content-Type: application/json" -d '{"query":"Quels sont mes comptes ?","conversationId":"demo"}'
```
