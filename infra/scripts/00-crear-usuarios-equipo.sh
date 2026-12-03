#!/bin/bash
# Crea un usuario IAM por companero, cada uno en un grupo con permisos minimos segun su rol.
# Todos quedan obligados a activar MFA (sin MFA no pueden hacer nada salvo configurarlo).
# Ejecutar UNA vez desde CloudShell con el usuario administrador (Javier).
# Uso: ./00-crear-usuarios-equipo.sh            (usa los nombres por defecto)
set -euo pipefail
source "$(dirname "$0")/comun.sh"
DIR="$(dirname "$0")/../iam/equipo"
ACC="$(aws sts get-caller-identity --query Account --output text)"

politica() { # politica <nombre> <archivo.json>  -> crea o actualiza politica administrada y devuelve ARN
  local arn="arn:aws:iam::$ACC:policy/$1"
  local doc; doc="$(sed "s/ACCOUNT_ID/$ACC/g" "$2")"
  if aws iam get-policy --policy-arn "$arn" >/dev/null 2>&1; then
    # IAM guarda maximo 5 versiones: se borra la mas antigua no default antes de crear otra
    local vieja; vieja="$(aws iam list-policy-versions --policy-arn "$arn" --query 'Versions[?!IsDefaultVersion]|[-1].VersionId' --output text)"
    [ "$vieja" != "None" ] && [ "$(aws iam list-policy-versions --policy-arn "$arn" --query 'length(Versions)')" -ge 5 ] && \
      aws iam delete-policy-version --policy-arn "$arn" --version-id "$vieja"
    aws iam create-policy-version --policy-arn "$arn" --policy-document "$doc" --set-as-default >/dev/null
  else
    aws iam create-policy --policy-name "$1" --policy-document "$doc" >/dev/null
  fi
  echo "$arn"
}

grupo() { # grupo <nombre> <arn...>
  local g="$1"; shift
  aws iam get-group --group-name "$g" >/dev/null 2>&1 || aws iam create-group --group-name "$g" >/dev/null
  for a in "$@"; do aws iam attach-group-policy --group-name "$g" --policy-arn "$a"; done
  echo "Grupo $g listo"
}

usuario() { # usuario <nombre> <grupo>
  local u="$1" g="$2"
  if ! aws iam get-user --user-name "$u" >/dev/null 2>&1; then
    aws iam create-user --user-name "$u" --tags "Key=Project,Value=$PROJECT" >/dev/null
    local pwd; pwd="$(openssl rand -base64 18 | tr -dc 'A-Za-z0-9' | head -c 14)Aa1!"
    aws iam create-login-profile --user-name "$u" --password "$pwd" --password-reset-required >/dev/null
    echo "Usuario $u creado. Contrasena temporal (entregar en persona, se cambia al primer ingreso): $pwd"
  else
    echo "Usuario $u ya existia"
  fi
  aws iam add-user-to-group --user-name "$u" --group-name "$g"
}

MFA="$(politica nubetransfer-exigir-mfa-y-region "$DIR/todos-exigir-mfa-y-region.json")"
CAMBIAR_PWD="arn:aws:iam::aws:policy/IAMUserChangePassword"
RO="arn:aws:iam::aws:policy/ReadOnlyAccess"

grupo nubetransfer-security "arn:aws:iam::aws:policy/AdministratorAccess" "$MFA"
grupo nubetransfer-backend  "$(politica nubetransfer-backend "$DIR/backend-ian.json")"     "$MFA" "$CAMBIAR_PWD"
grupo nubetransfer-database "$(politica nubetransfer-database "$DIR/database-felipe.json")" "$MFA" "$CAMBIAR_PWD"
grupo nubetransfer-pm       "$(politica nubetransfer-pm "$DIR/pm-vicente.json")" "$RO"     "$MFA" "$CAMBIAR_PWD"

# Politica de contrasenas de la cuenta
aws iam update-account-password-policy --minimum-password-length 12 --require-symbols --require-numbers \
  --require-uppercase-characters --require-lowercase-characters --allow-users-to-change-password \
  --password-reuse-prevention 3

usuario "${USER_SECURITY:-javier}"  nubetransfer-security
usuario "${USER_BACKEND:-ian}"      nubetransfer-backend
usuario "${USER_DATABASE:-felipe}"  nubetransfer-database
usuario "${USER_PM:-vicente}"       nubetransfer-pm

echo
echo "URL de ingreso para el equipo: https://$ACC.signin.aws.amazon.com/console"
echo "Cada uno: entrar, cambiar contrasena, y en su nombre (arriba a la derecha) -> Credenciales de seguridad -> Asignar MFA."
