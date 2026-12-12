# Red de NubeTransfer (resumen)

Definida en `cloudformation/nubetransfer-infra.yaml`. Región us-east-1.

**VPC: 10.0.0.0/26 (64 direcciones).** Se dividió en 4 subredes /28 de 16 direcciones cada una (AWS reserva 5 por subred, quedan 11 útiles). /28 es la subred más chica que permite AWS.

**Por qué este tamaño:** solo necesitamos 4 subredes y pocas IP. En total usamos unas 6 (2 EC2, el NAT Gateway y la RDS), así que usamos lo más chico que permite AWS: 4 subredes /28 dentro de una VPC /26. Un /16 (65.536 IP) era innecesario.

| Subred | CIDR | AZ | Tabla de rutas | 0.0.0.0/0 va a |
|---|---|---|---|---|
| publica-a | 10.0.0.0/28 (11 IP útiles) | a | rt-publica | Internet Gateway |
| privada-app-a | 10.0.0.16/28 (11 IP útiles) | a | rt-privada-app | NAT Gateway (solo salida) |
| privada-bd-a | 10.0.0.32/28 (11 IP útiles) | a | rt-bd-aislada | — (sin ruta) |
| privada-bd-b | 10.0.0.48/28 (11 IP útiles) | b | rt-bd-aislada | — (sin ruta) |

S3 Gateway Endpoint asociado a rt-publica y rt-privada-app (política: solo bucket de evidencias y repos de Amazon Linux).

| Security Group | Entrada | Salida |
|---|---|---|
| sg-gateway | 8443 (HTTPS) desde 0.0.0.0/0, el 80 y el 443 cerrados; 22 solo desde AdminCidr /32 (opcional, por defecto cerrado) | 8081-8083 a sg-app; 443 a Internet |
| sg-app | 8081-8083 solo desde sg-gateway | 5432 a sg-rds; 443 a Internet (vía NAT) |
| sg-rds | 5432 solo desde sg-app | ninguna |

Flujo: Cliente → HTTPS :8443 Gateway (Nginx con certificado Let's Encrypt; el puerto 80 no se usa por ser muy conocido) → :8081/8082/8083 EC2 App → :5432 RDS. La EC2 App sale por NAT a SQS, SSM, CloudWatch y Docker Hub; a S3 por el endpoint.
