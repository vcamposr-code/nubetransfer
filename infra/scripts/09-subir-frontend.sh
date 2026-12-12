#!/bin/bash
# Sube el frontend simple (frontend/index.html) a la EC2 Gateway sin SSH (SSM Run Command).
# Nginx lo sirve en http://<IP publica del gateway>/ , en el mismo origen que la API.
# Uso: ./09-subir-frontend.sh [ruta/a/index.html]
set -euo pipefail
source "$(dirname "$0")/comun.sh"
HTML="${1:-$(dirname "$0")/../../frontend/index.html}"
GW="$(salida GatewayInstanceId)"
B64="$(gzip -9c "$HTML" | base64 -w0)"
PARAMS="$(python3 -c 'import json,sys; b=sys.argv[1]; print(json.dumps({"commands":[
  "set -e", "mkdir -p /opt/gateway/www",
  "echo " + b + " | base64 -d | gunzip > /opt/gateway/www/index.html.new",
  "mv /opt/gateway/www/index.html.new /opt/gateway/www/index.html",
  "chmod 644 /opt/gateway/www/index.html", "ls -l /opt/gateway/www"]}))' "$B64")"
CMD_ID="$(aws ssm send-command --instance-ids "$GW" --document-name AWS-RunShellScript \
  --comment "Subir frontend NubeTransfer" --parameters "$PARAMS" --query Command.CommandId --output text)"
sleep 4
aws ssm wait command-executed --command-id "$CMD_ID" --instance-id "$GW" || true
aws ssm get-command-invocation --command-id "$CMD_ID" --instance-id "$GW" \
  --query '{Estado:Status,Salida:StandardOutputContent,Error:StandardErrorContent}' --output json
echo "Frontend: https://$(salida GatewayPublicIp | tr . -).sslip.io:8443/"
