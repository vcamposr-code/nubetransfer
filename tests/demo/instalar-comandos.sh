#!/bin/bash
# Instala en la EC2 App comandos cortos para la demo en vivo (se escriben directo en Session Manager,
# sin "sudo su" ni "cd"). Ejecutar una vez, desde la carpeta del repo en la EC2:
#   sudo bash tests/demo/instalar-comandos.sh
# Comandos que quedan:  demo, estado, simultaneas [N], apagar-cuentas, prender-cuentas, reiniciar-datos
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
install -d /opt/nubetransfer/demo
install -m 755 "$DIR/simultaneas.py" "$DIR/reiniciar-datos.sh" /opt/nubetransfer/demo/

cat > /usr/local/bin/demo <<'EOF'
#!/bin/bash
cat <<'TXT'
Comandos de la demo:
  estado            ver si los 3 microservicios estan arriba y el estado del Circuit Breaker
  simultaneas       caso 6: 20 transferencias al mismo tiempo (simultaneas 100 para 100)
  apagar-cuentas    caso 8: apaga el microservicio de cuentas
  prender-cuentas   caso 10: lo vuelve a levantar y espera a que responda
  reiniciar-datos   deja solo las cuentas 1 a 5 con saldo inicial y sin transferencias (pide confirmar)
TXT
EOF

cat > /usr/local/bin/estado <<'EOF'
#!/bin/bash
echo "Microservicios:"
for s in cuentas-service transferencias-service auditoria-service; do
  st="$(sudo docker inspect -f '{{.State.Status}}' "$s" 2>/dev/null || echo 'no existe')"
  [ "$st" = running ] && echo "  [ARRIBA]  $s" || echo "  [ABAJO]   $s ($st)"
done
cb="$(curl -s -m 5 localhost:8082/actuator/health | python3 -c "import json,sys; print(json.load(sys.stdin)['components']['circuitBreakers']['details']['cuentas']['details']['state'])" 2>/dev/null)"
case "$cb" in
  CLOSED)    echo "Circuit Breaker hacia cuentas: CLOSED (cerrado: todo normal)";;
  OPEN)      echo "Circuit Breaker hacia cuentas: OPEN (abierto: corta las llamadas a cuentas, responde 503 al instante)";;
  HALF_OPEN) echo "Circuit Breaker hacia cuentas: HALF_OPEN (semiabierto: probando si cuentas ya volvio)";;
  *)         echo "Circuit Breaker hacia cuentas: sin dato";;
esac
EOF

cat > /usr/local/bin/simultaneas <<'EOF'
#!/bin/bash
python3 /opt/nubetransfer/demo/simultaneas.py "$@"
EOF

cat > /usr/local/bin/apagar-cuentas <<'EOF'
#!/bin/bash
sudo docker stop cuentas-service >/dev/null && echo "Microservicio de cuentas APAGADO. En la pagina el indicador 'Cuentas' se pone rojo en unos segundos."
EOF

cat > /usr/local/bin/prender-cuentas <<'EOF'
#!/bin/bash
sudo docker start cuentas-service >/dev/null
echo -n "Levantando el microservicio de cuentas"
for i in $(seq 1 40); do
  if curl -fs -m 2 localhost:8081/actuator/health >/dev/null; then
    echo; echo "Microservicio de cuentas ARRIBA. Las transferencias pendientes se completan solas en unos 15 a 30 segundos."; exit 0
  fi
  echo -n "."; sleep 3
done
echo; echo "Todavia no responde; espera un poco y escribe: estado"
EOF

cat > /usr/local/bin/reiniciar-datos <<'EOF'
#!/bin/bash
sudo bash /opt/nubetransfer/demo/reiniciar-datos.sh
EOF

chmod 755 /usr/local/bin/{demo,estado,simultaneas,apagar-cuentas,prender-cuentas,reiniciar-datos}
echo "Comandos instalados. Escribe: demo"
