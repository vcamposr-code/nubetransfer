#!/bin/bash
# Despliega (o actualiza) la infraestructura y registra en SSM los valores no secretos
# que necesitan los servicios (host de RDS y URL de la cola).
# Uso:
#   ./03-desplegar-stack.sh                         # normal: con NAT y RDS
#   USE_LAB_ROLE=true ./03-desplegar-stack.sh       # AWS Academy Learner Lab
#   CREATE_NAT=false ./03-desplegar-stack.sh        # ahorro: sin NAT (ver informe)
#   ADMIN_CIDR=$(curl -s https://checkip.amazonaws.com)/32 ./03-desplegar-stack.sh
#   KEY_NAME=mi-llave ./03-desplegar-stack.sh       # llave opcional (por defecto sin llave, se usa Session Manager)
set -euo pipefail
source "$(dirname "$0")/comun.sh"
TEMPLATE="$(dirname "$0")/../cloudformation/nubetransfer-infra.yaml"

aws cloudformation deploy \
  --stack-name "$STACK" \
  --template-file "$TEMPLATE" \
  --capabilities CAPABILITY_NAMED_IAM \
  --parameter-overrides \
      ProjectName="$PROJECT" \
      UseLabRole="${USE_LAB_ROLE:-false}" \
      CreateNatGateway="${CREATE_NAT:-true}" \
      CreateRds="${CREATE_RDS:-true}" \
      AdminCidr="${ADMIN_CIDR:-}" \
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
