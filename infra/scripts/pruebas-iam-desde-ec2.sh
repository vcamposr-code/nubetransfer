#!/bin/bash
# EJECUTAR DENTRO DE LA EC2 APP (Session Manager). Demuestra privilegio minimo:
# lo permitido funciona y lo no permitido da AccessDenied. Sin access keys: usa el rol de la instancia.
set -uo pipefail
P="${PROJECT:-nubetransfer}"
R="${REGION:-us-east-1}"
export AWS_DEFAULT_REGION="$R"
ACC="$(aws sts get-caller-identity --query Account --output text)"
Q="$(aws ssm get-parameter --name "/$P/sqs/queue-url" --query Parameter.Value --output text)"
B="$P-evidencias-$ACC"

prueba() { # prueba <esperado> <descripcion> <comando...>
  local esperado="$1" desc="$2"; shift 2
  if out="$("$@" 2>&1)"; then r="PERMITIDO"; else r="DENEGADO"; fi
  [ "$r" = "$esperado" ] && ok="OK" || ok="REVISAR"
  printf '[%-7s] %-9s esperado=%-9s %s\n' "$ok" "$r" "$esperado" "$desc"
  [ "$r" = "DENEGADO" ] && echo "          $(echo "$out" | grep -o 'AccessDenied[^:]*\|not authorized[^.]*' | head -1)"
}

echo "Identidad (credenciales temporales del rol, no access keys):"
aws sts get-caller-identity --query Arn --output text
echo "Archivos de credenciales en disco: $(ls ~/.aws/credentials 2>/dev/null || echo 'ninguno')"
echo

prueba PERMITIDO "Enviar mensaje a transferencias-eventos" \
  aws sqs send-message --queue-url "$Q" --message-body '{"tipo":"PruebaIAM","eventId":"iam-test"}'
prueba PERMITIDO "Leer parametro SecureString del proyecto (sin mostrarlo)" \
  aws ssm get-parameter --name "/$P/db/cuentas/password" --with-decryption --query Parameter.Name
prueba PERMITIDO "Subir evidencia a s3://$B/evidencias/" \
  bash -c "echo prueba-iam | aws s3 cp - s3://$B/evidencias/prueba-iam.txt"
prueba DENEGADO  "Listar todos los buckets S3" aws s3api list-buckets
prueba DENEGADO  "Leer/descargar del bucket (solo puede escribir)" aws s3 cp "s3://$B/evidencias/prueba-iam.txt" -
prueba DENEGADO  "Subir fuera del prefijo evidencias/" bash -c "echo x | aws s3 cp - s3://$B/otro/x.txt"
prueba DENEGADO  "Borrar la cola SQS" aws sqs delete-queue --queue-url "$Q"
prueba DENEGADO  "Purgar la cola SQS" aws sqs purge-queue --queue-url "$Q"
prueba DENEGADO  "Leer parametros fuera de /$P/" aws ssm get-parameter --name /otro-proyecto/secreto
prueba DENEGADO  "Escribir parametros SSM" aws ssm put-parameter --name "/$P/hack" --value x --type String
prueba DENEGADO  "Crear usuarios IAM" aws iam create-user --user-name hacker
prueba DENEGADO  "Lanzar instancias EC2" aws ec2 run-instances --image-id ami-12345678 --instance-type t3.micro --dry-run
prueba DENEGADO  "Ver instancias RDS" aws rds describe-db-instances
echo
echo "Nota: en Learner Lab (LabRole) varias pruebas DENEGADO saldran PERMITIDO; eso es la limitacion"
echo "documentada en el informe y la razon de la politica ideal en infra/iam/."
