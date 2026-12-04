#!/bin/bash
# Escenario 5: Circuit Breaker y recuperacion. Ejecutar DENTRO de la EC2 App (Session Manager),
# en la carpeta del repo. En local tambien funciona (mismos nombres de contenedor y puertos).
set -u
T=http://localhost:8082
J='Content-Type: application/json'
RUN=$(date +%s)

estado_cb() {
  curl -s "$T/actuator/health" | python3 -c \
   "import json,sys; d=json.load(sys.stdin)['components']['circuitBreakers']['details']['cuentas']['details']; print('Circuito:', d['state'], '| fallas:', d['failedCalls'], '| rechazadas:', d['notPermittedCalls'])" 2>/dev/null \
   || curl -s "$T/actuator/health"
}

echo "== 1) Estado inicial"; estado_cb
echo "== 2) Se detiene cuentas-service"; docker stop cuentas-service >/dev/null
for i in 1 2 3; do
  echo "-- transferencia $i (espera 503 SERVICIO_NO_DISPONIBLE)"
  curl -s -w "  [HTTP %{http_code} en %{time_total}s]\n" -X POST "$T/transferencias" -H "$J" \
       -H "Idempotency-Key: cb-$RUN-$i" -d '{"origenId":1,"destinoId":2,"monto":1000}'
done
echo "== 3) Circuito abierto (OPEN): las llamadas se rechazan al instante"; estado_cb
echo "== 4) Se levanta cuentas-service"; docker start cuentas-service >/dev/null
echo "   esperando 45 s (arranque + HALF_OPEN + job de recuperacion cada 15 s)..."; sleep 45
echo "== 5) Circuito de nuevo CLOSED"; estado_cb
echo "== 6) Transiciones registradas:"
curl -s "$T/actuator/circuitbreakerevents" | python3 -c \
 "import json,sys; [print(' ', e['creationTime'][11:19], e['stateTransition']) for e in json.load(sys.stdin)['circuitBreakerEvents'] if e['type']=='STATE_TRANSITION']"
echo "== 7) Las transferencias atascadas quedaron COMPLETADAS por el job:"
curl -s "$T/transferencias?cuentaId=1" | python3 -c \
 "import json,sys; [print(' ', t['id'][:8], t['estado'], t['monto']) for t in json.load(sys.stdin)[:4]]"
