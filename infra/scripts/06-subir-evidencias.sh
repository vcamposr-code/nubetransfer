#!/bin/bash
# Sube la carpeta local de evidencias al bucket privado (cifrado SSE-S3, versionado).
set -euo pipefail
source "$(dirname "$0")/comun.sh"
FECHA="${FECHA:-$(date +%F)}"
BUCKET="$(salida EvidenciasBucketName)"
aws s3 sync "evidencias/$FECHA/" "s3://$BUCKET/evidencias/$FECHA/" --sse AES256
aws s3 ls "s3://$BUCKET/evidencias/$FECHA/" --recursive --human-readable
