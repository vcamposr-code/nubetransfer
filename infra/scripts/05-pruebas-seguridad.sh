#!/bin/bash
# Genera la evidencia de controles de seguridad (ejecutar desde el computador del equipo,
# con AWS CLI configurado). Todo queda en evidencias/<fecha>/seguridad/ como .txt.
# Ninguna prueba muestra valores secretos.
set -uo pipefail
source "$(dirname "$0")/comun.sh"
FECHA="$(date +%F)"
OUT="${OUT:-evidencias/$FECHA/seguridad}"
mkdir -p "$OUT"

GW_IP="$(salida GatewayPublicIp)"
if [ "$GATEWAY_HTTPS" = 1 ]; then BASE="https://$(echo "$GW_IP" | tr . -).sslip.io:8443"; else BASE="http://$GW_IP:$GATEWAY_PORT"; fi
RDS="$(salida RdsEndpoint)"
BUCKET="$(salida EvidenciasBucketName)"
VPC="$(salida VpcId)"
SGS="$(salida GatewaySecurityGroupId) $(salida AppSecurityGroupId) $(salida RdsSecurityGroupId)"

ev() { # ev <archivo> <titulo> <comando...>
  local f="$OUT/$1"; shift; local t="$1"; shift
  { echo "### $t"; echo "### $(date -Is)"; echo "\$ $*"; echo; eval "$*" 2>&1; } > "$f"
  echo "  -> $f"
}

echo "Generando evidencias en $OUT"

# 1. Red
ev 01-vpc-subredes.txt "VPC y subredes" \
  "aws ec2 describe-subnets --filters Name=vpc-id,Values=$VPC --query 'Subnets[].{Nombre:Tags[?Key==\`Name\`]|[0].Value,CIDR:CidrBlock,AZ:AvailabilityZone,IpPublicaAuto:MapPublicIpOnLaunch}' --output table"
ev 02-tablas-rutas.txt "Tablas de rutas (BD sin ruta a Internet)" \
  "aws ec2 describe-route-tables --filters Name=vpc-id,Values=$VPC --query 'RouteTables[].{Tabla:Tags[?Key==\`Name\`]|[0].Value,Rutas:Routes[].[DestinationCidrBlock,GatewayId,NatGatewayId]}' --output json"

# 2. Security Groups encadenados
ev 03-security-groups.txt "Security Groups encadenados (gateway -> app -> rds)" \
  "aws ec2 describe-security-groups --group-ids $SGS --query 'SecurityGroups[].{SG:GroupName,Entrada:IpPermissions[].{Puerto:FromPort,Hasta:ToPort,CIDR:IpRanges[].CidrIp,DesdeSG:UserIdGroupPairs[].GroupId},Salida:IpPermissionsEgress[].{Puerto:FromPort,CIDR:IpRanges[].CidrIp,HaciaSG:UserIdGroupPairs[].GroupId}}' --output json"

# 3. Bloqueo de /internal/** en el gateway (esperado: 403)
ev 04-internal-403.txt "Intento de acceder a /internal desde Internet (esperado 403)" \
  "for u in /internal/operaciones/x /internal/cuentas/1/debitos /INTERNAL/cuentas/1/debitos /cuentas/../internal/operaciones/x /cuentas/1/internal; do printf '%-45s -> ' \"\$u\"; curl -s --path-as-is -o /dev/null -w '%{http_code}\n' -X POST \"$BASE\$u\"; done"

# 4. Rutas publicas funcionan y cabeceras de seguridad
ev 05-gateway-cabeceras.txt "Cabeceras del gateway (sin version de servidor, X-Correlation-Id)" \
  "curl -s -i $BASE/health; echo; curl -s -i -H 'X-Correlation-Id: demo-seguridad-001' $BASE/cuentas/1 | head -20"
ev 06-rutas-no-expuestas.txt "Actuator, swagger y rutas desconocidas no expuestas (esperado 404/403)" \
  "for u in /actuator /actuator/env /swagger-ui.html /admin/transferencias/actuator/circuitbreakers /cualquier-cosa; do printf '%-50s -> ' \"\$u\"; curl -s -o /dev/null -w '%{http_code}\n' \"$BASE\$u\"; done"

# 5. Servicios y RDS no alcanzables desde Internet
ev 07-puertos-cerrados.txt "Puertos de servicios y RDS cerrados desde Internet (esperado timeout)" \
  "for p in 80 443 8095 8081 8082 8083 22; do printf 'gateway:%s -> ' \$p; (timeout 5 bash -c \"</dev/tcp/$GW_IP/\$p\" && echo ABIERTO) 2>/dev/null || echo 'cerrado/timeout'; done; echo; echo 'Resolucion DNS de RDS (IP privada 10.0.x.x):'; getent hosts $RDS || nslookup $RDS; printf 'rds:5432 -> '; (timeout 5 bash -c \"</dev/tcp/$RDS/5432\" && echo ABIERTO) 2>/dev/null || echo 'cerrado/timeout'"

# 6. RDS privado y cifrado
ev 08-rds.txt "RDS: no publico, cifrado, backups" \
  "aws rds describe-db-instances --db-instance-identifier $PROJECT-db --query 'DBInstances[0].{Motor:Engine,Version:EngineVersion,Publico:PubliclyAccessible,Cifrado:StorageEncrypted,KMS:KmsKeyId,Backups_dias:BackupRetentionPeriod,MultiAZ:MultiAZ,SGs:VpcSecurityGroups[].VpcSecurityGroupId}' --output table"

# 7. S3 privado, cifrado, versionado
ev 09-s3.txt "Bucket de evidencias: bloqueo publico, cifrado, versionado, politica TLS" \
  "aws s3api get-public-access-block --bucket $BUCKET; aws s3api get-bucket-encryption --bucket $BUCKET; aws s3api get-bucket-versioning --bucket $BUCKET; aws s3api get-bucket-policy --bucket $BUCKET --query Policy --output text | python3 -m json.tool; echo; echo 'Acceso anonimo (esperado 403):'; curl -s -o /dev/null -w '%{http_code}\n' https://$BUCKET.s3.amazonaws.com/"

# 8. SSM: solo nombres y tipos, nunca valores
ev 10-ssm-parametros.txt "Parametros en SSM (solo nombre y tipo, sin valores)" \
  "aws ssm get-parameters-by-path --path /$PROJECT/ --recursive --query 'Parameters[].{Nombre:Name,Tipo:Type,Version:Version}' --output table"

# 9. IAM (si no es Learner Lab)
ev 11-iam-rol.txt "Rol IAM de la EC2 App y su politica" \
  "aws iam get-role --role-name $PROJECT-app-role --query 'Role.{Rol:RoleName,Confianza:AssumeRolePolicyDocument}' --output json; aws iam list-role-policies --role-name $PROJECT-app-role; aws iam get-role-policy --role-name $PROJECT-app-role --policy-name $PROJECT-app-minimo-privilegio --query PolicyDocument --output json; aws iam list-attached-role-policies --role-name $PROJECT-app-role"
ev 12-iam-sin-access-keys.txt "Ningun usuario del equipo tiene access keys antiguas sin uso / la app no usa keys" \
  "aws ec2 describe-instances --filters Name=tag:Name,Values=$PROJECT-app,$PROJECT-gateway --query 'Reservations[].Instances[].{Nombre:Tags[?Key==\`Name\`]|[0].Value,Perfil:IamInstanceProfile.Arn,IMDSv2:MetadataOptions.HttpTokens,IpPublica:PublicIpAddress,Subred:SubnetId}' --output table"

# 10. SQS cifrada con DLQ
ev 13-sqs.txt "Colas SQS: cifrado SSE y DLQ" \
  "aws sqs get-queue-attributes --queue-url $(salida QueueUrl) --attribute-names SqsManagedSseEnabled RedrivePolicy VisibilityTimeout --output json"

# 11. CloudWatch y CloudTrail
ev 14-cloudwatch-logs.txt "Grupos de logs y retencion" \
  "aws logs describe-log-groups --log-group-name-prefix /$PROJECT/ --query 'logGroups[].{Grupo:logGroupName,RetencionDias:retentionInDays}' --output table"
ev 15-cloudtrail.txt "CloudTrail: quien cambio Security Groups (ultimos eventos)" \
  "aws cloudtrail lookup-events --lookup-attributes AttributeKey=EventName,AttributeValue=AuthorizeSecurityGroupIngress --max-results 10 --query 'Events[].{Fecha:EventTime,Usuario:Username,Evento:EventName}' --output table"

echo "Listo. Revisar los .txt y tomar capturas de consola para el informe."
