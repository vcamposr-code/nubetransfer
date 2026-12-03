#!/bin/bash
# Ahorro de creditos: ./07-apagar-encender.sh apagar | encender
# (El NAT Gateway cobra aunque las EC2 esten apagadas: para ahorrarlo, redesplegar con CREATE_NAT=false)
set -euo pipefail
source "$(dirname "$0")/comun.sh"
read -r -a IDS <<< "$(salida AppInstanceId) $(salida GatewayInstanceId)"
case "${1:-}" in
  apagar)
    aws ec2 stop-instances --instance-ids "${IDS[@]}" --output table
    aws rds stop-db-instance --db-instance-identifier "$PROJECT-db" --query DBInstance.DBInstanceStatus || true ;;
  encender)
    aws rds start-db-instance --db-instance-identifier "$PROJECT-db" --query DBInstance.DBInstanceStatus || true
    aws ec2 start-instances --instance-ids "${IDS[@]}" --output table
    echo "Ojo: la IP publica del gateway cambia al encender. Nueva IP:"
    sleep 20; aws ec2 describe-instances --instance-ids "$(salida GatewayInstanceId)" --query 'Reservations[0].Instances[0].PublicIpAddress' --output text ;;
  *) echo "Uso: $0 apagar|encender"; exit 1 ;;
esac
