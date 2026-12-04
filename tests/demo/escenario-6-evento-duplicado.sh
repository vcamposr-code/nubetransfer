#!/bin/bash
# Escenario 6: evento en SQS y duplicado ignorado. Ejecutar DENTRO de la EC2 App (o en local).
# Reenvia a SQS el ultimo evento del outbox: auditoria lo recibe dos veces y solo lo registra una.
set -u
EV=$(curl -s localhost:8082/internal/outbox | python3 -c "import json,sys; print(json.load(sys.stdin)[0]['eventId'])")
echo "Ultimo evento del outbox: $EV"
curl -s -X POST "localhost:8082/internal/outbox/$EV/reenviar"; echo
sleep 8
echo "En auditoria (vecesRecibido debe ser 2, pero hay UNA sola fila):"
curl -s localhost:8083/auditoria/eventos | python3 -c \
 "import json,sys; [print(' ', e['eventId'], e['tipo'], 'vecesRecibido =', e['vecesRecibido']) for e in json.load(sys.stdin) if e['eventId']=='$EV']"
echo "Log del consumidor:"
docker logs auditoria-service 2>&1 | grep "duplicado ignorado" | tail -1
