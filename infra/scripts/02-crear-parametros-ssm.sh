#!/bin/bash
# Crea las contrasenas de BD y el token interno como SecureString en SSM Parameter Store.
# Se generan al azar y NUNCA se imprimen ni se guardan en archivos. Ejecutar UNA vez, antes del stack.
set -euo pipefail
source "$(dirname "$0")/comun.sh"

crear_secreto() { # crear_secreto <ruta> <descripcion>
  local ruta="/$PROJECT/$1"
  if aws ssm get-parameter --name "$ruta" >/dev/null 2>&1; then
    echo "Ya existe $ruta (no se modifica)"
    return
  fi
  # 32 caracteres alfanumericos (evita caracteres que rompan URLs JDBC o el .env)
  local valor
  valor="$(openssl rand -base64 48 | tr -dc 'A-Za-z0-9' | head -c 32)"
  aws ssm put-parameter --name "$ruta" --type SecureString --value "$valor" \
    --description "$2" --tags "Key=Project,Value=$PROJECT" >/dev/null
  unset valor
  echo "Creado $ruta (SecureString)"
}

crear_secreto db/master/password          "Usuario maestro RDS (solo administracion)"
crear_secreto db/cuentas/password         "Usuario cuentas_app (esquema cuentas)"
crear_secreto db/transferencias/password  "Usuario transferencias_app (esquema transferencias)"
crear_secreto db/auditoria/password       "Usuario auditoria_app (esquema auditoria)"
crear_secreto internal/token              "Token X-Internal-Token entre servicios"

echo
aws ssm get-parameters-by-path --path "/$PROJECT/" --recursive \
  --query "Parameters[].{Nombre:Name,Tipo:Type}" --output table
