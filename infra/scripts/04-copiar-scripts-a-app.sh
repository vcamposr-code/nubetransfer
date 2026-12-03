#!/bin/bash
# Copia desde CloudShell a la EC2 App (/opt/nubetransfer) los archivos que se ejecutan alla,
# sin SSH ni llaves: usa SSM Run Command. Ejecutar despues del Paso de despliegue.
set -euo pipefail
source "$(dirname "$0")/comun.sh"
BASE="$(cd "$(dirname "$0")/../.." && pwd)"
APP="$(salida AppInstanceId)"
CMDS=()
for f in db/seguridad/usuarios-por-servicio.sql db/seguridad/prueba-aislamiento.sql \
         infra/scripts/crear-usuarios-bd.sh infra/scripts/pruebas-iam-desde-ec2.sh; do
  dest="/opt/$PROJECT/$(basename "$f")"
  CMDS+=("echo $(base64 -w0 "$BASE/$f") | base64 -d > $dest")
done
CMDS+=("chmod 750 /opt/$PROJECT/*.sh" "chown -R ec2-user:ec2-user /opt/$PROJECT" "ls -l /opt/$PROJECT")
PARAMS="$(python3 -c 'import json,sys; print(json.dumps({"commands": sys.argv[1:]}))' "${CMDS[@]}")"
CMD_ID="$(aws ssm send-command --instance-ids "$APP" --document-name AWS-RunShellScript \
  --comment "Copiar scripts de seguridad" --parameters "$PARAMS" --query Command.CommandId --output text)"
sleep 6
aws ssm get-command-invocation --command-id "$CMD_ID" --instance-id "$APP" \
  --query '{Estado:Status,Salida:StandardOutputContent,Error:StandardErrorContent}' --output json
