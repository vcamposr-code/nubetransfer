# Red de NubeTransfer (resumen)

Definida en `cloudformation/nubetransfer-infra.yaml`. Región us-east-1.

| Subred | CIDR | AZ | Tabla de rutas | 0.0.0.0/0 va a |
|---|---|---|---|---|
| publica-a | 10.0.1.0/24 | a | rt-publica | Internet Gateway |
| privada-app-a | 10.0.2.0/24 | a | rt-privada-app | NAT Gateway (solo salida) |
| privada-bd-a | 10.0.3.0/24 | a | rt-bd-aislada | — (sin ruta) |
| privada-bd-b | 10.0.4.0/24 | b | rt-bd-aislada | — (sin ruta) |

S3 Gateway Endpoint asociado a rt-publica y rt-privada-app (política: solo bucket de evidencias y repos de Amazon Linux).

| Security Group | Entrada | Salida |
|---|---|---|
| sg-gateway | 80, 443 desde 0.0.0.0/0; 22 solo desde AdminCidr /32 (opcional, por defecto cerrado) | 8081-8083 a sg-app; 443 a Internet |
| sg-app | 8081-8083 solo desde sg-gateway | 5432 a sg-rds; 443 a Internet (vía NAT) |
| sg-rds | 5432 solo desde sg-app | ninguna |

Flujo: Cliente → :80 Gateway (Nginx) → :8081/8082/8083 EC2 App → :5432 RDS. La EC2 App sale por NAT a SQS, SSM, CloudWatch y Docker Hub; a S3 por el endpoint.
