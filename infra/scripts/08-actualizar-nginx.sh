#!/bin/bash
# Aplica gateway/nginx.conf en la EC2 Gateway y (re)levanta el contenedor Nginx, sin SSH (SSM Run Command).
# Valida la configuracion con "nginx -t" antes de reemplazarla.
set -euo pipefail
source "$(dirname "$0")/comun.sh"
CONF="${1:-$(dirname "$0")/../../gateway/nginx.conf}"
GW="$(salida GatewayInstanceId)"
APP_IP="$(salida AppPrivateIp)"
ADMIN_IP="${ADMIN_HTTP_CIDR:-127.0.0.1/32}"   # IP del equipo que puede ver /admin (demo del Circuit Breaker)
B64="$(sed -e "s/APP_PRIVATE_IP/$APP_IP/g" -e "s|ADMIN_CIDR|$ADMIN_IP|g" "$CONF" | base64 -w0)"
PARAMS="$(python3 - "$B64" "$REGION" "$PROJECT" <<'PY'
import json, sys
b64, region, project = sys.argv[1:4]
cmds = [
  "set -e",
  "mkdir -p /opt/gateway/www",
  f"echo {b64} | base64 -d > /opt/gateway/nginx.conf.new",
  "docker run --rm -v /opt/gateway/nginx.conf.new:/etc/nginx/nginx.conf:ro nginx:1.27-alpine nginx -t",
  "mv /opt/gateway/nginx.conf.new /opt/gateway/nginx.conf",
  "docker rm -f gateway >/dev/null 2>&1 || true",
  ("docker run -d --name gateway --restart unless-stopped -p 80:80 "
   "-v /opt/gateway/nginx.conf:/etc/nginx/nginx.conf:ro -v /opt/gateway/www:/usr/share/nginx/html:ro --log-driver awslogs "
   f"--log-opt awslogs-region={region} --log-opt awslogs-group=/{project}/gateway "
   "--log-opt awslogs-stream=nginx nginx:1.27-alpine"),
  "sleep 3",
  "docker ps --filter name=gateway --format '{{.Names}} {{.Status}}'",
]
print(json.dumps({"commands": cmds}))
PY
)"
CMD_ID="$(aws ssm send-command --instance-ids "$GW" --document-name AWS-RunShellScript \
  --comment "Actualizar nginx.conf y levantar el gateway" --parameters "$PARAMS" \
  --query Command.CommandId --output text)"
echo "Comando enviado ($CMD_ID). Esperando resultado..."
sleep 5
aws ssm wait command-executed --command-id "$CMD_ID" --instance-id "$GW" || true
aws ssm get-command-invocation --command-id "$CMD_ID" --instance-id "$GW" \
  --query '{Estado:Status,Salida:StandardOutputContent,Error:StandardErrorContent}' --output json
