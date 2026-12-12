# NubeTransfer · Cloud Banking Lab UTEM

Sistema de transferencias entre cuentas ficticias con 3 microservicios (Spring Boot), patrón Saga con compensación, mensajería con Amazon SQS y despliegue en AWS con controles de seguridad. Todos los montos y usuarios son ficticios.

**Equipo Dijkstra:** Vicente Campos (Project Manager), Ian Tseng (Backend Developer), Felipe Poblete (Database Engineer), Javier Guerra (Cloud Security Engineer).

| Componente | Puerto | Qué hace |
|---|---|---|
| `gateway` (Nginx) | 80 (local: 8080) | Única entrada pública. Enruta la API, bloquea `/internal/**`, rate limit, logs JSON con `X-Correlation-Id` y sirve el frontend en `/` |
| `cuentas-service` | 8081 | Cuentas, saldos y movimientos (débito, crédito y reversa idempotentes por `operacionId`) |
| `transferencias-service` | 8082 | Orquestador Saga, `Idempotency-Key`, Circuit Breaker y Retry (Resilience4j), outbox hacia SQS y job de recuperación |
| `auditoria-service` | 8083 | Consume la cola SQS y registra cada evento una sola vez (deduplicación por `eventId`) |
| PostgreSQL 16 | 5432 | Un esquema y un usuario por servicio (RDS en AWS) |

## Estructura del repositorio

```
services/            3 microservicios Java 11 (Maven, Dockerfile multi-etapa)
gateway/             nginx.conf (AWS) y nginx.local.conf (local, generado del anterior)
frontend/            index.html: interfaz simple servida por el gateway
tests/postman/       colección Postman y entornos (local y AWS)
tests/demo/          scripts bash de los escenarios de la demo
db/                  modelo ER, consultas de evidencia, usuarios por servicio
infra/               CloudFormation, políticas IAM, scripts 00 a 99 y network.md
docs/                guía del backend, sección de seguridad del informe e informe técnico
docker-compose.yml       entorno local completo (sin AWS)
docker-compose.aws.yml   despliegue en la EC2 App (RDS + SQS reales)
```

## 1. Ejecutar en local (sin gastar créditos)

Requisitos: Docker con Docker Compose v2. No hace falta Java ni Maven: las imágenes compilan el código.

```bash
docker compose up -d --build      # la primera vez tarda 5 a 10 minutos
docker compose ps                 # 6 contenedores arriba
curl -s localhost:8080/cuentas/1/saldo
```

- Frontend: http://localhost:8080/
- API por el gateway: http://localhost:8080 (`/cuentas`, `/transferencias`, `/auditoria`)
- Consola de la cola (ElasticMQ, reemplaza a SQS en local): http://localhost:9325

Cuentas demo: **1** = 100.000, **2** = 50.000, **3** = 1.000, **4** = 10.000 BLOQUEADA.

Las contraseñas `local` de `docker-compose.yml` solo existen en este entorno. En AWS los secretos vienen de SSM Parameter Store.

Para apagar: `docker compose down` (agrega `-v` para borrar los datos).

## 2. Pruebas

### Postman (recomendado para la demo)

1. *Import* → `tests/postman/NubeTransfer.postman_collection.json` y los dos entornos de la misma carpeta.
2. Elige el entorno **NubeTransfer Local** o **NubeTransfer AWS** (en este último cambia `baseUrl` por `https://<ip-con-guiones>.sslip.io:8443`, por ejemplo `https://100-56-242-176.sslip.io:8443`; en AWS el gateway solo acepta HTTPS en el 8443 y los puertos 80 y 443 están cerrados).
3. *Run collection* con las carpetas 0 a 3. Cada ejecución crea cuentas nuevas, así que se puede repetir sin reiniciar la base.

| Carpeta | Casos |
|---|---|
| 0. Preparación | Gateway arriba y 3 cuentas nuevas |
| 1. Casos que funcionan | Transferencia 201 COMPLETADA, historial CREADA → DEBITADA → COMPLETADA, saldos antes y después, evento en auditoría vía SQS |
| 2. Casos que fallan | 422 fondos insuficientes (saldo intacto), 422 misma cuenta, 400 monto negativo, 400 sin `Idempotency-Key`, 404 cuenta y transferencia inexistentes, cuenta bloqueada → COMPENSADA con reversa, 403 `/internal`, 403 método no permitido, 404 ruta inexistente |
| 3. Duplicados e idempotencia | Reenvío con la misma clave: 200 con la misma transferencia y `Idempotent-Replayed: true`; misma clave con otro monto: 409; un solo débito en movimientos |
| 4. Circuit breaker (manual) | Con `cuentas-service` detenido: 503 controlado, el circuito pasa a OPEN y rechaza al instante; al levantarlo vuelve a CLOSED y el job completa la transferencia pendiente |

La carpeta 4 se corre sola y a mano: su descripción en Postman trae los pasos. En AWS, las consultas del estado del circuito (`/admin/transferencias/actuator`) solo responden a la IP indicada en `ADMIN_HTTP_CIDR` al desplegar.

Por línea de comandos, con [newman](https://www.npmjs.com/package/newman):

```bash
newman run tests/postman/NubeTransfer.postman_collection.json \
  -e tests/postman/NubeTransfer-Local.postman_environment.json \
  --folder "0. Preparacion" --folder "1. Casos que funcionan" \
  --folder "2. Casos que fallan (rechazos controlados)" --folder "3. Duplicados e idempotencia"
```

Resultado de referencia en local: carpetas 0 a 3 con 28 requests y 84 pruebas en verde (`tests/postman/resultado-local.txt`); carpeta 4 con 11 requests y 43 pruebas en verde (`tests/postman/resultado-local-circuit-breaker.txt`).

### Prueba de carga (transferencias simultáneas)

```bash
python3 tests/carga/prueba-carga.py --url http://localhost:8080                                   # por el gateway (con rate limit)
python3 tests/carga/prueba-carga.py --url http://localhost:8082 --cuentas-url http://localhost:8081 --rafagas 100,500,1000,2000
python3 tests/carga/prueba-carga.py --url http://localhost:8082 --cuentas-url http://localhost:8081 --carrera 1000
```

Lanza ráfagas de transferencias al mismo tiempo (con un 10 % de duplicados) y verifica que el dinero cuadre y que ningún saldo quede negativo. En local: 2000 simultáneas sin errores, y en la carrera (saldo 50 contra 1000 transferencias de 1) pasan exactamente 50.

### Scripts bash y pruebas unitarias

```bash
./tests/demo/escenarios-1-a-4.sh localhost:8080       # exitosa, rechazada, duplicado, compensada
./tests/demo/escenario-5-circuit-breaker.sh           # en la EC2 App o en local
./tests/demo/escenario-6-evento-duplicado.sh          # evento SQS duplicado, auditoría lo registra una vez
cd services && mvn test                               # pruebas del orquestador Saga (requiere Java 11 y Maven)
```

## 3. Desplegar en AWS

Todo se hace desde **AWS CloudShell** (us-east-1) con un usuario IAM con MFA. El paso a paso completo, con capturas a tomar y qué hacer si algo falla, está en [`GUIA-DESPLIEGUE-AWS.md`](GUIA-DESPLIEGUE-AWS.md).

```bash
./infra/scripts/00-crear-usuarios-equipo.sh        # una vez: usuarios IAM del equipo, MFA obligatorio
./infra/scripts/01-alerta-presupuesto.sh           # una vez: alerta de presupuesto
./infra/scripts/02-crear-parametros-ssm.sh         # secretos aleatorios en Parameter Store (SecureString)
ADMIN_HTTP_CIDR=$(curl -s https://checkip.amazonaws.com)/32 \
  ./infra/scripts/03-desplegar-stack.sh            # VPC, SG, RDS, SQS, S3, logs, roles y 2 EC2 (15 a 25 min)
./infra/scripts/04-copiar-scripts-a-app.sh         # scripts a la EC2 App, sin SSH
```

En la EC2 App (Session Manager, sin puerto 22):

```bash
sudo su - ec2-user
/opt/nubetransfer/crear-usuarios-bd.sh             # un usuario de BD por servicio
/opt/nubetransfer/cargar-secretos.sh               # genera /opt/nubetransfer/.env.aws (600) desde SSM
git clone <url-del-repo> nubetransfer && cd nubetransfer
docker compose --env-file /opt/nubetransfer/.env.aws -f docker-compose.aws.yml up -d --build
```

De vuelta en CloudShell:

```bash
./infra/scripts/09-subir-frontend.sh               # sube frontend/index.html al gateway
./infra/scripts/10-activar-https.sh                # HTTPS en el 8443 (Let's Encrypt) y cierra los demas puertos
./infra/scripts/05-pruebas-seguridad.sh            # evidencias de controles en evidencias/<fecha>/
./infra/scripts/06-subir-evidencias.sh             # evidencias al bucket S3 privado
./infra/scripts/07-apagar-encender.sh apagar       # al terminar la sesión (la IP del gateway cambia al encender)
./infra/scripts/99-eliminar-todo.sh                # al final del semestre
```

Para aplicar un cambio de red (como el paso de /16 a /26) hay que borrar el stack con `99-eliminar-todo.sh` y volver a correr `03-desplegar-stack.sh`: CloudFormation no puede reemplazar en caliente la VPC con una RDS de nombre fijo. Los parámetros SSM y el bucket de evidencias se conservan y el script 03 reutiliza el bucket.

Si se cambia `gateway/nginx.conf`, se aplica con `./infra/scripts/08-actualizar-nginx.sh` y se regeneran las copias con `python3 infra/scripts/sincronizar-nginx.py gateway/nginx.conf gateway/nginx.local.conf infra/cloudformation/nubetransfer-infra.yaml`.

### Red

VPC **10.0.0.0/26** con 4 subredes **/28**. Solo necesitamos 4 subredes y unas 6 IP, así que usamos lo más chico que permite AWS: subredes /28 (11 IP útiles cada una).

| Subred | CIDR | Contiene | Salida a Internet |
|---|---|---|---|
| Pública | 10.0.0.0/28 | EC2 Gateway (Nginx), NAT Gateway | Internet Gateway |
| Privada app | 10.0.0.16/28 | EC2 App (3 microservicios) | Solo salida, por NAT |
| Privada BD A | 10.0.0.32/28 | RDS PostgreSQL | Ninguna |
| Privada BD B | 10.0.0.48/28 | Segunda AZ, requisito de RDS | Ninguna |

Detalle de rutas y Security Groups en [`infra/network.md`](infra/network.md); controles de seguridad en [`docs/seguridad/seccion-informe-seguridad.md`](docs/seguridad/seccion-informe-seguridad.md).

## 4. Sin secretos en el repositorio

- Las contraseñas de BD y el token interno se generan al azar en SSM Parameter Store (SecureString con KMS). Nadie los escribe ni los conoce.
- Las EC2 usan roles IAM (credenciales temporales vía IMDSv2): no hay access keys en el código, el `.env` ni las imágenes.
- `.gitignore` excluye `.env`, llaves y credenciales. `.env.example` solo trae nombres de variables.
- Gitleaks revisa cada push (`.github/workflows/gitleaks.yml`). Para revisarlo a mano: `gitleaks dir . --config .gitleaks.toml`.

## 5. Documentación

- [Informe técnico](docs/INFORME-TECNICO.md)
- [Guía de despliegue en AWS](GUIA-DESPLIEGUE-AWS.md)
- [Guía del backend y referencia de la API](docs/backend/GUIA-BACKEND.md)
- [Guía de la demo en vivo: los 11 casos, comandos y servicios de AWS](docs/GUIA-DEMO.md)
- [Controles de seguridad](docs/seguridad/seccion-informe-seguridad.md) y [diagrama de arquitectura](docs/seguridad/diagrama-arquitectura-aws.png)
- [Modelo de datos](db/modelo-er.dbml)
