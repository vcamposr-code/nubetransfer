#!/bin/bash
# Elimina el stack despues de la entrega final (11 dic). RDS deja un snapshot final y el bucket
# de evidencias se conserva (DeletionPolicy: Retain). Pide confirmacion.
set -euo pipefail
source "$(dirname "$0")/comun.sh"
read -r -p "Escribe ELIMINAR para borrar el stack $STACK: " c
[ "$c" = "ELIMINAR" ] || { echo "Cancelado"; exit 1; }
SNAP="$PROJECT-final-$(date +%Y%m%d%H%M)"
if aws rds describe-db-instances --db-instance-identifier "$PROJECT-db" >/dev/null 2>&1; then
  echo "Creando snapshot final $SNAP (respaldo antes de borrar)..."
  aws rds create-db-snapshot --db-instance-identifier "$PROJECT-db" --db-snapshot-identifier "$SNAP" >/dev/null
  aws rds wait db-snapshot-available --db-snapshot-identifier "$SNAP"
fi
aws cloudformation delete-stack --stack-name "$STACK"
aws cloudformation wait stack-delete-complete --stack-name "$STACK"
echo "Stack eliminado. Quedan: bucket de evidencias, snapshot final de RDS y parametros SSM."
