#!/bin/bash
# Variables comunes. Se pueden sobrescribir antes de ejecutar: PROJECT=... REGION=... ./01-...
export PROJECT="${PROJECT:-nubetransfer}"
export REGION="${REGION:-us-east-1}"
export STACK="${STACK:-nubetransfer-infra}"
export AWS_DEFAULT_REGION="$REGION"
# Git Bash en Windows convierte "/nubetransfer/..." en rutas de Windows y rompe los nombres SSM
export MSYS_NO_PATHCONV=1
# Puerto HTTP inicial del gateway (parametro GatewayPort del stack; no se usa el 80)
GATEWAY_PORT="${GATEWAY_PORT:-8095}"
# Con HTTPS activado (10-activar-https.sh) el gateway se usa en https://<ip-con-guiones>.sslip.io:8443
GATEWAY_HTTPS="${GATEWAY_HTTPS:-1}"

salida() { # salida <OutputKey>
  aws cloudformation describe-stacks --stack-name "$STACK" \
    --query "Stacks[0].Outputs[?OutputKey=='$1'].OutputValue" --output text
}
