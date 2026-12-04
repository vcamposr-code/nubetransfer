#!/bin/bash
# Prueba de concurrencia: 20 debitos SIMULTANEOS de 10.000 sobre la cuenta 3 (Demo C, saldo bajo).
# Esperado: solo se aplican los que alcanzan con el saldo, el resto da 422 FONDOS_INSUFICIENTES,
# y el saldo NUNCA queda negativo. Ejecutar DENTRO de la EC2 App (o en local), en la raiz del repo.
# Usa el endpoint interno de cuentas-service (Nginx lo bloquea desde fuera).
set -u
URL=http://localhost:8081
CUENTA=${1:-3}
MONTO=${2:-10000}
H=(-H "Content-Type: application/json")
# En AWS cuentas-service exige el token interno
if [ -r /opt/nubetransfer/.env.aws ]; then
  TOKEN=$(grep '^INTERNAL_TOKEN=' /opt/nubetransfer/.env.aws | cut -d= -f2-)
  [ -n "$TOKEN" ] && H+=(-H "X-Internal-Token: $TOKEN")
fi
RUN=$(date +%s)
echo "Saldo antes: $(curl -s $URL/cuentas/$CUENTA/saldo)"
for i in $(seq 1 20); do
  curl -s -o /dev/null -w "%{http_code}\n" -X POST "$URL/internal/cuentas/$CUENTA/debitos" "${H[@]}" \
       -d "{\"operacionId\":\"conc-$RUN-$i\",\"monto\":$MONTO}" &
done > /tmp/conc-$RUN.txt
wait
echo "Resultados (201 = aplicado, 422 = sin fondos):"
sort /tmp/conc-$RUN.txt | uniq -c
echo "Saldo despues: $(curl -s $URL/cuentas/$CUENTA/saldo)"
echo "Nota: esto descuenta dinero real de la cuenta demo; para restaurar los datos se puede crear una cuenta nueva con POST /cuentas y usarla aqui:"
echo "  bash db/consultas/04-prueba-concurrencia.sh <idCuentaNueva> 1000"
