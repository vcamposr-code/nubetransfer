#!/bin/bash
# Despliega (o actualiza) la infraestructura y registra en SSM los valores no secretos
# que necesitan los servicios (host de RDS y URL de la cola).
# Uso:
#   ./03-desplegar-stack.sh                         # normal: con NAT y RDS
#   USE_LAB_ROLE=true ./03-desplegar-stack.sh       # AWS Academy Learner Lab
#   CREATE_NAT=false ./03-desplegar-stack.sh        # ahorro: sin NAT (ver informe)
#   ADMIN_CIDR=$(curl -s https://checkip.amazonaws.com)/32 ./03-desplegar-stack.sh       # SSH (no recomendado)
#   ADMIN_HTTP_CIDR=$(curl -s https://checkip.amazonaws.com)/32 ./03-desplegar-stack.sh  # /admin para demo Circuit Breaker en Postman
#   KEY_NAME=mi-llave ./03-desplegar-stack.sh       # llave opcional (por defecto sin llave, se usa Session Manager)
set -euo pipefail
source "$(dirname "$0")/comun.sh"
TEMPLATE="$(dirname "$0")/../cloudformation/nubetransfer-infra.yaml"

# El bucket de evidencias se conserva al borrar el stack (Retain). Si quedo de un despliegue
# anterior, no se vuelve a crear (CloudFormation fallaria porque el nombre ya existe).
BUCKET="$PROJECT-evidencias-$(aws sts get-caller-identity --query Account --output text)"
if aws cloudformation describe-stack-resource --stack-name "$STACK" --logical-resource-id EvidenciasBucket >/dev/null 2>&1; then
  CREATE_BUCKET=true      # ya pertenece al stack
elif aws s3api head-bucket --bucket "$BUCKET" >/dev/null 2>&1; then
  CREATE_BUCKET=false     # quedo de un despliegue anterior: se reutiliza
  echo "Se reutiliza el bucket existente $BUCKET"
else
  CREATE_BUCKET=true
fi

aws cloudformation deploy \
  --stack-name "$STACK" \
  --template-file "$TEMPLATE" \
  --capabilities CAPABILITY_NAMED_IAM \
  --parameter-overrides \
      ProjectName="$PROJECT" \
      UseLabRole="${USE_LAB_ROLE:-false}" \
      CreateNatGateway="${CREATE_NAT:-true}" \
      CreateRds="${CREATE_RDS:-true}" \
      CreateEvidenciasBucket="$CREATE_BUCKET" \
      AdminCidr="${ADMIN_CIDR:-}" \
      AdminHttpCidr="${ADMIN_HTTP_CIDR:-}" \
      KeyName="${KEY_NAME:-}" \
  --tags Project="$PROJECT"

if [ "${CREATE_RDS:-true}" = "true" ]; then
  aws ssm put-parameter --name "/$PROJECT/db/host" --type String --overwrite \
    --value "$(salida RdsEndpoint)" >/dev/null
fi
aws ssm put-parameter --name "/$PROJECT/sqs/queue-url" --type String --overwrite \
  --value "$(salida QueueUrl)" >/dev/null

echo
aws cloudformation describe-stacks --stack-name "$STACK" \
  --query "Stacks[0].Outputs[].{Salida:OutputKey,Valor:OutputValue}" --output table
echo
echo "Siguiente: entrar a la EC2 App con Session Manager:"
echo "  aws ssm start-session --target $(salida AppInstanceId)"
