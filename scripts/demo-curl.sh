#!/usr/bin/env bash
# Preuves curl des scenarios de demo 3, 4 et 6 (voir README, « Scenarios de demonstration »).
#   bash scripts/demo-curl.sh            # les trois scenarios
#   bash scripts/demo-curl.sh 3          # scenario 3 seulement (403)
#   bash scripts/demo-curl.sh 4          # scenario 4 seulement (depot Telegram interrompu)
#   bash scripts/demo-curl.sh 6 [AAAA-MM]  # scenario 6 seulement (releves mensuels, mois precedent par defaut)
# Prerequis : services demarres, curl. Les scenarios 4 et 6 lisent EBANK_CHATBOT_CLIENT_SECRET dans l'environnement ou dans
# .env (jamais affiche). Mots de passe des comptes de demo : ceux documentes dans le README.
set -u
cd "$(dirname "$0")/.."
if [ -z "${EBANK_CHATBOT_CLIENT_SECRET:-}" ] && [ -f .env ]; then
  EBANK_CHATBOT_CLIENT_SECRET=$(sed -n 's/^EBANK_CHATBOT_CLIENT_SECRET=//p' .env | tr -d '\r"')
fi
GW=${GATEWAY_URL:-http://localhost:8888}
KC=${KEYCLOAK_URL:-http://localhost:8080}/realms/ebank/protocol/openid-connect/token
CREDIT=${CREDIT_SERVICE_URL:-http://localhost:8084}     # serveur MCP de credit-service (appele par le chatbot)
FAIL=0

ok()   { printf '  \033[32mOK\033[0m  %s\n' "$1"; }
ko()   { printf '  \033[31mKO\033[0m  %s\n' "$1"; FAIL=$((FAIL + 1)); }
expect() { [ "$2" = "$3" ] && ok "$1 -> HTTP $2" || ko "$1 -> HTTP $2 (attendu $3)"; }
field()  { sed -n "s/.*\"$1\":\"\{0,1\}\([^\",}]*\).*/\1/p" | head -1; }
user_token() {
  curl -s "$KC" -d grant_type=password -d client_id=ebank-demo-cli -d "username=$1" -d "password=$2" | field access_token
}
# code HTTP seul : curl -s -o /dev/null -w '%{http_code}' ...
code() { curl -s -o /dev/null -w '%{http_code}' "$@"; }

# session MCP (transport SSE), comme le chatbot : mcp_open JETON, puis mcp '{...}', reponses dans $SSE, puis mcp_close
mcp_open() {
  MCP_TOKEN=$1; SSE=$(mktemp)
  curl -sN "$CREDIT/sse" -H "Authorization: Bearer $MCP_TOKEN" > "$SSE" &
  MCP_PID=$!
  for _ in 1 2 3 4 5 6 7 8 9 10; do grep -q '^data:' "$SSE" && break; sleep 0.5; done
  MCP_ENDPOINT=$(grep -m1 '^data:' "$SSE" | sed 's/^data://' | tr -d '\r ')
  mcp '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"curl","version":"1"}}}'
  mcp '{"jsonrpc":"2.0","method":"notifications/initialized"}'
}
mcp() { curl -s -o /dev/null -X POST "$CREDIT$MCP_ENDPOINT" -H "Authorization: Bearer $MCP_TOKEN" -H 'Content-Type: application/json' -d "$1"; sleep 1; }
mcp_close() { kill "$MCP_PID" 2>/dev/null; rm -f "$SSE"; }

TOKEN_C1=$(user_token client1 Client1-demo)
TOKEN_C2=$(user_token client2 Client2-demo)
TOKEN_CONS=$(user_token conseiller1 Conseiller1-demo)
[ -n "$TOKEN_C1" ] && [ -n "$TOKEN_C2" ] && [ -n "$TOKEN_CONS" ] || { echo "Jetons Keycloak indisponibles : Keycloak est-il demarre ?"; exit 2; }

scenario3() {
  echo "== Scenario 3 : l'API refuse (403) un autre client, le tableau de bord et la decision a un client"
  local body id ref
  body=$(curl -s -X POST "$GW/credit-service/api/credits" -H "Authorization: Bearer $TOKEN_C1" \
    -H 'Content-Type: application/json' -d '{"amount":42000,"durationMonths":24}')
  id=$(echo "$body" | field id); ref=$(echo "$body" | field reference)
  [ -n "$id" ] && ok "client1 depose la demande $ref (id $id)" || { ko "depot client1 : $body"; return; }

  expect "client2 lit la demande de client1      GET  /credits/$id" \
    "$(code "$GW/credit-service/api/credits/$id" -H "Authorization: Bearer $TOKEN_C2")" 403
  expect "client2 liste toutes les demandes      GET  /credits" \
    "$(code "$GW/credit-service/api/credits" -H "Authorization: Bearer $TOKEN_C2")" 403
  expect "client1 ouvre le tableau de bord       GET  /credits/stats" \
    "$(code "$GW/credit-service/api/credits/stats" -H "Authorization: Bearer $TOKEN_C1")" 403
  expect "client1 ouvre l'activite des comptes   GET  /analytics/summary" \
    "$(code "$GW/analytics-service/api/analytics/summary" -H "Authorization: Bearer $TOKEN_C1")" 403
  expect "client1 accepte sa propre demande      PUT  /credits/$id/decision" \
    "$(code -X PUT "$GW/credit-service/api/credits/$id/decision" -H "Authorization: Bearer $TOKEN_C1" \
        -H 'Content-Type: application/json' -d '{"decision":"ACCEPTER"}')" 403
  expect "sans jeton                             GET  /credits/$id" \
    "$(code "$GW/credit-service/api/credits/$id")" 401
  expect "client1 lit sa propre demande          GET  /credits/$id" \
    "$(code "$GW/credit-service/api/credits/$id" -H "Authorization: Bearer $TOKEN_C1")" 200
  # nettoyage : le conseiller (seul autorise) refuse la demande de test
  expect "conseiller1 refuse la demande de test  PUT  /credits/$id/decision" \
    "$(code -X PUT "$GW/credit-service/api/credits/$id/decision" -H "Authorization: Bearer $TOKEN_CONS" \
        -H 'Content-Type: application/json' -d '{"decision":"REFUSER","reason":"Demande de test du script curl"}')" 200
}

scenario4() {
  echo "== Scenario 4 : un depot Telegram interrompu avant confirmation ne cree aucune demande"
  [ -n "${EBANK_CHATBOT_CLIENT_SECRET:-}" ] || { ko "EBANK_CHATBOT_CLIENT_SECRET absente (environnement ou .env)"; return; }
  local BOT CHAT=990000004 linkcode before after total_before total_after
  BOT=$(curl -s "$KC" -d grant_type=client_credentials -d client_id=ebank-chatbot \
        --data-urlencode "client_secret=$EBANK_CHATBOT_CLIENT_SECRET" | field access_token)
  [ -n "$BOT" ] && ok "jeton du chatbot (client credentials ebank-chatbot)" || { ko "jeton du chatbot refuse"; return; }

  # 1. liaison d'un chat de test a client2 (comme /lier CODE envoye au bot)
  linkcode=$(curl -s -X POST "$GW/credit-service/api/telegram/link-code" -H "Authorization: Bearer $TOKEN_C2" | field code)
  expect "chat $CHAT relie a client2 avec le code a usage unique" \
    "$(code -X POST "$GW/credit-service/api/telegram/links" -H "Authorization: Bearer $BOT" \
        -H 'Content-Type: application/json' -d "{\"chatId\":$CHAT,\"code\":\"$linkcode\"}")" 200

  before=$(curl -s "$GW/credit-service/api/credits/me" -H "Authorization: Bearer $TOKEN_C2" | grep -o '"reference"' | wc -l)
  total_before=$(curl -s "$GW/credit-service/api/credits/stats" -H "Authorization: Bearer $TOKEN_CONS" | field total)

  # 2. session MCP (transport SSE), comme le chatbot
  mcp_open "$BOT"

  # 3. le bot prepare un brouillon (montant et duree recueillis) : ce n'est pas une demande
  mcp "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"preparerDemandeCredit\",\"arguments\":{\"chatId\":$CHAT,\"messageId\":1,\"montant\":45000,\"dureeMois\":36}}}"
  grep '"id":2' "$SSE" | grep -q 'BROUILLON PRET' && ok "brouillon prepare (45 000 MAD, 36 mois), non enregistre" || ko "brouillon non prepare"
  curl -s "$GW/credit-service/api/telegram/drafts/$CHAT" -H "Authorization: Bearer $BOT" | grep -q '"pending":true' \
    && ok "brouillon en attente de confirmation" || ko "brouillon introuvable"
  after=$(curl -s "$GW/credit-service/api/credits/me" -H "Authorization: Bearer $TOKEN_C2" | grep -o '"reference"' | wc -l)
  [ "$before" = "$after" ] && ok "aucune demande creee pour client2 ($before -> $after)" || ko "demande creee ($before -> $after)"

  # 4. le client abandonne (« non ») : le brouillon est supprime, une confirmation tardive est refusee
  mcp "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"annulerDemandeCredit\",\"arguments\":{\"chatId\":$CHAT,\"messageId\":2}}}"
  grep '"id":3' "$SSE" | grep -q 'BROUILLON ANNULE' && ok "echange interrompu : brouillon annule" || ko "annulation"
  mcp "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"confirmerDemandeCredit\",\"arguments\":{\"chatId\":$CHAT,\"messageId\":3}}}"
  grep '"id":4' "$SSE" | grep -q 'REFUS' && ok "confirmation apres interruption refusee" || ko "confirmation acceptee"
  mcp_close

  after=$(curl -s "$GW/credit-service/api/credits/me" -H "Authorization: Bearer $TOKEN_C2" | grep -o '"reference"' | wc -l)
  total_after=$(curl -s "$GW/credit-service/api/credits/stats" -H "Authorization: Bearer $TOKEN_CONS" | field total)
  [ "$before" = "$after" ] && [ "$total_before" = "$total_after" ] \
    && ok "toujours aucune demande : client2 $before -> $after, total conseiller $total_before -> $total_after" \
    || ko "demandes modifiees : client2 $before -> $after, total $total_before -> $total_after"
  expect "deliaison du chat de test" "$(code -X DELETE "$GW/credit-service/api/telegram/link" -H "Authorization: Bearer $TOKEN_C2")" 204
}

scenario6() {
  local month=${1:-$(date -d "$(date +%Y-%m-01) -1 day" +%Y-%m)} ST="$GW/statement-service/api/statements"
  local first second read count_before count_after one id body bot linkcode CHAT=990000006
  echo "== Scenario 6 : releves mensuels de $month (Spring Batch), relance sans doublon"
  mine() { curl -s "$ST/me" -H "Authorization: Bearer $1"; }

  expect "client1 lance le job                   POST /statements/runs" \
    "$(code -X POST "$ST/runs?month=$month" -H "Authorization: Bearer $TOKEN_C1")" 403
  first=$(curl -s -X POST "$ST/runs?month=$month" -H "Authorization: Bearer $TOKEN_CONS"); read=$(echo "$first" | field read)
  [ "$(echo "$first" | field status)" = COMPLETED ] && [ "${read:-0}" -gt 0 ] \
    && ok "job termine : $read comptes actifs, $(echo "$first" | field created) crees, $(echo "$first" | field existing) deja existants" \
    || { ko "job : $first"; return; }

  # montants d'un releve de client1 : ouverture + credits - debits = cloture
  one=$(mine "$TOKEN_C1" | tr '{' '\n' | grep "\"month\":\"$month\"" | head -1); id=$(echo "$one" | field id)
  echo "$one" | awk -v o="$(echo "$one" | field openingBalance)" -v c="$(echo "$one" | field totalCredit)" \
    -v d="$(echo "$one" | field totalDebit)" -v e="$(echo "$one" | field closingBalance)" \
    '{ x=o+c-d-e; exit !(o != "" && x<0.005 && x>-0.005) }' \
    && ok "releve $id : $(echo "$one" | field openingBalance) + $(echo "$one" | field totalCredit) - $(echo "$one" | field totalDebit) = $(echo "$one" | field closingBalance) MAD" \
    || ko "montants incoherents : $one"
  curl -s "$ST/me/$id/pdf" -H "Authorization: Bearer $TOKEN_C1" | head -c 5 | grep -q '%PDF-' && ok "client1 telecharge le PDF du releve $id" || ko "PDF"
  expect "client2 lit le releve de client1       GET  /statements/me/$id" "$(code "$ST/me/$id" -H "Authorization: Bearer $TOKEN_C2")" 404

  count_before=$(mine "$TOKEN_C1" | grep -o '"accountId"' | wc -l)
  second=$(curl -s -X POST "$ST/runs?month=$month" -H "Authorization: Bearer $TOKEN_CONS")
  count_after=$(mine "$TOKEN_C1" | grep -o '"accountId"' | wc -l)
  [ "$(echo "$second" | field created)" = 0 ] && [ "$(echo "$second" | field existing)" = "$read" ] && [ "$count_before" = "$count_after" ] \
    && ok "job relance pour $month : 0 cree, $read deja existants, client1 garde $count_after releves" || ko "relance : $second"
  expect "mois en cours refuse                   POST /statements/runs" \
    "$(code -X POST "$ST/runs?month=$(date +%Y-%m)" -H "Authorization: Bearer $TOKEN_CONS")" 400

  # outil MCP consulterMesReleves, avec un chat de test relie a client2
  [ -n "${EBANK_CHATBOT_CLIENT_SECRET:-}" ] || { ko "EBANK_CHATBOT_CLIENT_SECRET absente (environnement ou .env)"; return; }
  bot=$(curl -s "$KC" -d grant_type=client_credentials -d client_id=ebank-chatbot \
        --data-urlencode "client_secret=$EBANK_CHATBOT_CLIENT_SECRET" | field access_token)
  linkcode=$(curl -s -X POST "$GW/credit-service/api/telegram/link-code" -H "Authorization: Bearer $TOKEN_C2" | field code)
  expect "chat $CHAT relie a client2" "$(code -X POST "$GW/credit-service/api/telegram/links" -H "Authorization: Bearer $bot" \
        -H 'Content-Type: application/json' -d "{\"chatId\":$CHAT,\"code\":\"$linkcode\"}")" 200
  mcp_open "$bot"
  mcp "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"consulterMesReleves\",\"arguments\":{\"chatId\":$CHAT,\"messageId\":1,\"mois\":\"$month\"}}}"
  mcp "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"consulterMesReleves\",\"arguments\":{\"chatId\":123456,\"messageId\":1}}}"
  grep '"id":2' "$SSE" | grep -q 'Solde de cl' && ok "MCP : le chat relie recoit les releves de client2" || ko "MCP : $(grep '"id":2' "$SSE")"
  grep '"id":3' "$SSE" | grep -q 'REFUS' && ok "MCP : un chat non relie est refuse" || ko "MCP : chat non relie"
  mcp_close
  expect "deliaison du chat de test" "$(code -X DELETE "$GW/credit-service/api/telegram/link" -H "Authorization: Bearer $TOKEN_C2")" 204
}

case "${1:-all}" in
  3) scenario3 ;;
  4) scenario4 ;;
  6) scenario6 "${2:-}" ;;
  *) scenario3; scenario4; scenario6 ;;
esac
echo
[ "$FAIL" -eq 0 ] && echo "Tous les controles sont OK" || echo "$FAIL controle(s) en echec"
exit "$FAIL"
