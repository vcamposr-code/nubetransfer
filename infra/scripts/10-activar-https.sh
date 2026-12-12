#!/bin/bash
# Activa HTTPS en el gateway (puerto 8443) con un certificado gratuito de Let's Encrypt, sin SSH (SSM Run Command).
# - Nombre del certificado: <ip-con-guiones>.sslip.io (sslip.io resuelve ese nombre a la IP publica; no hace falta dominio propio).
#   ACM no sirve aqui: sus certificados solo se pueden usar en ALB/CloudFront, no dentro de una EC2.
# - Validacion TLS-ALPN-01 por el puerto 443, abierto solo mientras se emite el certificado. El puerto 80 nunca se usa.
# - Al usar este script se aceptan los terminos de servicio de Let's Encrypt. No se registra ningun correo.
# - Al terminar, el Security Group del gateway queda solo con el 8443.
# El certificado dura 90 dias: para renovarlo basta con volver a ejecutar este script.
set -euo pipefail
source "$(dirname "$0")/comun.sh"
GW="$(salida GatewayInstanceId)"
GW_IP="$(salida GatewayPublicIp)"
SG="$(salida GatewaySecurityGroupId)"
HOST="$(echo "$GW_IP" | tr . -).sslip.io"
HTTP_PORT="${HTTP_PORT:-8095}"   # puerto HTTP anterior del gateway, se cierra al final

abrir()  { aws ec2 authorize-security-group-ingress --group-id "$SG" --ip-permissions "IpProtocol=tcp,FromPort=$1,ToPort=$1,IpRanges=[{CidrIp=0.0.0.0/0,Description=\"$2\"}]" >/dev/null 2>&1 || true; }
cerrar() { aws ec2 revoke-security-group-ingress --group-id "$SG" --ip-permissions "IpProtocol=tcp,FromPort=$1,ToPort=$1,IpRanges=[{CidrIp=0.0.0.0/0}]" >/dev/null 2>&1 || true; }

echo "== 1) Certificado para $HOST (puerto 443 abierto solo durante la validacion)"
abrir 443 "Validacion Lets Encrypt (temporal)"
PARAMS="$(python3 - "$HOST" <<'PY'
import json, sys
h = sys.argv[1]
cmds = [
  "set -e",
  "mkdir -p /opt/gateway/lego /opt/gateway/tls",
  # Se emite (o renueva) solo si no hay certificado o le quedan menos de 30 dias
  f"if [ -f /opt/gateway/lego/certificates/{h}.crt ] && openssl x509 -checkend 2592000 -noout -in /opt/gateway/lego/certificates/{h}.crt; then echo 'Certificado vigente, no se renueva'; "
  f"else docker run --rm -p 443:443 -v /opt/gateway/lego:/.lego goacme/lego:v5.10.2 run --accept-tos --domains {h} --tls --tls.address :443 --path /.lego 2>&1 | tail -3; fi",
  f"install -m 600 /opt/gateway/lego/certificates/{h}.crt /opt/gateway/tls/cert.crt",
  f"install -m 600 /opt/gateway/lego/certificates/{h}.key /opt/gateway/tls/cert.key",
  "printf '%s\\n' 'listen 8443 ssl;' 'ssl_certificate /etc/nginx/tls/cert.crt;' 'ssl_certificate_key /etc/nginx/tls/cert.key;' "
  "'ssl_protocols TLSv1.2 TLSv1.3;' 'ssl_session_cache shared:SSL:1m;' 'ssl_session_timeout 10m;' > /opt/gateway/tls/tls.conf",
  "openssl x509 -noout -subject -issuer -enddate -in /opt/gateway/tls/cert.crt",
]
print(json.dumps({"commands": cmds}))
PY
)"
CMD_ID="$(aws ssm send-command --instance-ids "$GW" --document-name AWS-RunShellScript \
  --comment "Certificado HTTPS del gateway" --parameters "$PARAMS" --query Command.CommandId --output text)"
sleep 5
aws ssm wait command-executed --command-id "$CMD_ID" --instance-id "$GW" || true
aws ssm get-command-invocation --command-id "$CMD_ID" --instance-id "$GW" \
  --query '{Estado:Status,Salida:StandardOutputContent,Error:StandardErrorContent}' --output json
cerrar 443

echo "== 2) Abrir 8443 y levantar Nginx con HTTPS"
abrir 8443 "HTTPS publico al gateway (Lets Encrypt)"
"$(dirname "$0")/08-actualizar-nginx.sh" >/dev/null
sleep 3
curl -fsS --retry 3 --retry-delay 3 "https://$HOST:8443/health" || { echo "HTTPS no responde: no se cierra el puerto $HTTP_PORT"; exit 1; }
echo

echo "== 3) Cerrar el puerto HTTP anterior ($HTTP_PORT) y el 80"
cerrar "$HTTP_PORT"; cerrar 80
aws ec2 describe-security-groups --group-ids "$SG" --query "SecurityGroups[0].IpPermissions[].[FromPort,IpRanges[0].CidrIp]" --output text
echo "Listo: https://$HOST:8443/"
