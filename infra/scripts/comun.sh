#!/bin/bash
# Variables comunes. Se pueden sobrescribir antes de ejecutar: PROJECT=... REGION=... ./01-...
export PROJECT="${PROJECT:-nubetransfer}"
export REGION="${REGION:-us-east-1}"
export STACK="${STACK:-nubetransfer-infra}"
export AWS_DEFAULT_REGION="$REGION"

salida() { # salida <OutputKey>
  aws cloudformation describe-stacks --stack-name "$STACK" \
    --query "Stacks[0].Outputs[?OutputKey=='$1'].OutputValue" --output text
}
