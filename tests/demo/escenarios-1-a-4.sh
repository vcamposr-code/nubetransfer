#!/bin/bash
# Escenarios 1 a 4 de la demo, por el gateway (entrada unica).
# Uso:  ./tests/demo/escenarios-1-a-4.sh <IP-del-gateway>      (en AWS)
#       ./tests/demo/escenarios-1-a-4.sh localhost:8080        (en local)
# Cada ejecucion usa claves de idempotencia nuevas, asi se puede repetir.
set -u
GW="${1:?Indica la IP del gateway, ej: ./escenarios-1-a-4.sh 3.85.10.20}"
B="http://$GW"
RUN=$(date +%s)
J='Content-Type: application/json'

titulo() { printf '\n\033[1;34m=== %s ===\033[0m\n' "$1"; }
saldo()  { printf 'Cuenta %s: ' "$1"; curl -s "$B/cuentas/$1/saldo"; echo; }
post()   { curl -s -i -X POST "$B/transferencias" -H "$J" -H "Idempotency-Key: $1" -d "$2" | grep -E '^HTTP|^Idempotent|^\{'; echo; }

titulo "Saldos iniciales"
saldo 1; saldo 2; saldo 3

titulo "Escenario 1: transferencia EXITOSA A(1) -> B(2) por 10.000 (espera 201 COMPLETADA)"
post "esc1-$RUN" '{"origenId":1,"destinoId":2,"monto":10000}'
saldo 1; saldo 2

titulo "Escenario 2: RECHAZADA por fondos C(3) -> A(1) por 50.000 (espera 422 FONDOS_INSUFICIENTES)"
post "esc2-$RUN" '{"origenId":3,"destinoId":1,"monto":50000}'
saldo 3

titulo "Escenario 3: DUPLICADO, mismo Idempotency-Key del escenario 1 (espera 200, Idempotent-Replayed: true, sin nuevo debito)"
post "esc1-$RUN" '{"origenId":1,"destinoId":2,"monto":10000}'
saldo 1
echo "Movimientos de la cuenta 1 (solo un DEBITO por esta transferencia):"
curl -s "$B/cuentas/1/movimientos" | head -c 600; echo

titulo "Escenario 4: COMPENSADA, A(1) -> D(4, bloqueada) por 5.000 (espera 201 COMPENSADA y saldo de A igual)"
saldo 1
RESP=$(curl -s -X POST "$B/transferencias" -H "$J" -H "Idempotency-Key: esc4-$RUN" -d '{"origenId":1,"destinoId":4,"monto":5000}')
echo "$RESP"
ID=$(echo "$RESP" | sed -n 's/.*"id":"\([0-9a-f-]*\)".*/\1/p')
saldo 1
echo "Historial de la Saga:"
curl -s "$B/transferencias/$ID/historial"; echo

titulo "Extra: /internal bloqueado desde fuera (espera 403)"
curl -s -o /dev/null -w "HTTP %{http_code}\n" "$B/internal/operaciones/x"

titulo "Escenario 6 (parcial): eventos recibidos por auditoria desde SQS"
sleep 4
curl -s "$B/auditoria/eventos" | head -c 800; echo
