#!/bin/bash
# Crea una alerta de presupuesto mensual: avisa por correo al 50%, 80% y 100% del monto, y si el pronostico supera el 100%.
# Uso: ./01-alerta-presupuesto.sh correo@ejemplo.com [monto_usd]   (por defecto 30 USD)
# IncludeCredit=false: mide el gasto real aunque lo paguen los creditos (si no, siempre marcaria 0).
set -euo pipefail
source "$(dirname "$0")/comun.sh"
CORREO="${1:?Uso: $0 correo@ejemplo.com [monto_usd]}"
MONTO="${2:-30}"
ACC="$(aws sts get-caller-identity --query Account --output text)"
notif() { echo "{\"Notification\":{\"NotificationType\":\"$1\",\"ComparisonOperator\":\"GREATER_THAN\",\"Threshold\":$2,\"ThresholdType\":\"PERCENTAGE\"},\"Subscribers\":[{\"SubscriptionType\":\"EMAIL\",\"Address\":\"$CORREO\"}]}"; }
aws budgets create-budget --account-id "$ACC" \
  --budget "{\"BudgetName\":\"$PROJECT-mensual\",\"BudgetLimit\":{\"Amount\":\"$MONTO\",\"Unit\":\"USD\"},\"TimeUnit\":\"MONTHLY\",\"BudgetType\":\"COST\",\"CostTypes\":{\"IncludeCredit\":false}}" \
  --notifications-with-subscribers "[$(notif ACTUAL 50),$(notif ACTUAL 80),$(notif ACTUAL 100),$(notif FORECASTED 100)]"
echo "Presupuesto $PROJECT-mensual de US\$$MONTO creado. AWS enviara los avisos a $CORREO."
