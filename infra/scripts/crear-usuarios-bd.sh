#!/bin/bash
# EJECUTAR DENTRO DE LA EC2 APP (Session Manager). Es la unica maquina que llega a RDS (sg-rds).
# Crea un usuario PostgreSQL por servicio, cada uno duenio solo de su esquema.
# Las contrasenas se leen de SSM y se pasan a psql como variables (no quedan en el historial).
set -euo pipefail
P="${PROJECT:-nubetransfer}"
R="${REGION:-us-east-1}"
get() { aws ssm get-parameter --region "$R" --name "/$P/$1" --with-decryption --query Parameter.Value --output text; }

DB_HOST="$(get db/host)"
PGPASSWORD="$(get db/master/password)"
export PGPASSWORD
SQL="${1:-/opt/$P/usuarios-por-servicio.sql}"

psql "host=$DB_HOST port=5432 dbname=nubetransfer user=nubeadmin sslmode=require" \
  -v ON_ERROR_STOP=1 \
  -v cuentas_pwd="$(get db/cuentas/password)" \
  -v transferencias_pwd="$(get db/transferencias/password)" \
  -v auditoria_pwd="$(get db/auditoria/password)" \
  -f "$SQL"
unset PGPASSWORD
echo "Usuarios y esquemas creados."
