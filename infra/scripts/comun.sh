#!/bin/bash
# Variables comunes. Se pueden sobrescribir antes de ejecutar: PROJECT=... REGION=... ./01-...
export PROJECT="${PROJECT:-nubetransfer}"
export REGION="${REGION:-us-east-1}"
export STACK="${STACK:-nubetransfer-infra}"
export AWS_DEFAULT_REGION="$REGION"
# Git Bash en Windows convierte "/nubetransfer/..." en rutas de Windows y rompe los nombres SSM
export MSYS_NO_PATHCONV=1

salida() { # salida <OutputKey>
  aws cloudformation describe-stacks --stack-name "$STACK" \
    --query "Stacks[0].Outputs[?OutputKey=='$1'].OutputValue" --output text
}
