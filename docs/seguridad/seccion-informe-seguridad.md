# Controles de seguridad

*Sección del informe técnico. Responsable: Javier, Cloud Security Engineer.*

## 1. Enfoque

La pauta pide desplegar en EC2 dentro de una VPC con subredes y Security Groups, aplicar IAM de privilegio mínimo, no exponer credenciales en el código, documentar el acceso a la base de datos y demostrar registros básicos. Nuestro diseño aplica **defensa en profundidad**: cada capa (red, identidad, secretos, aplicación, datos y registro) tiene su propio control. Si una capa falla, las demás siguen protegiendo el sistema. Toda la infraestructura está definida como código en CloudFormation (`infra/cloudformation/nubetransfer-infra.yaml`). Así es reproducible, revisable en el repositorio y se puede eliminar por completo al terminar.

Todos los datos son ficticios. Por alcance quedan fuera la autenticación de usuarios finales, HTTPS con dominio propio y la alta disponibilidad, que la pauta no exige.

## 2. Diseño de red

| Recurso | CIDR / AZ | Ruta por defecto | Contiene |
|---|---|---|---|
| VPC `nubetransfer-vpc` | 10.0.0.0/26 (64 IP) | | |
| Subred pública | 10.0.0.0/28, AZ a | Internet Gateway | EC2 Gateway (Nginx), NAT Gateway |
| Subred privada de app | 10.0.0.16/28, AZ a | NAT Gateway (solo salida) | EC2 App (3 microservicios en Docker), sin IP pública |
| Subred privada BD A | 10.0.0.32/28, AZ a | **Ninguna** (solo `local`) | RDS PostgreSQL |
| Subred privada BD B | 10.0.0.48/28, AZ b | **Ninguna** (solo `local`) | Requisito de RDS (grupo de subredes en 2 AZ) |

- **Una sola entrada pública.** Solo la EC2 Gateway tiene IP pública y acepta tráfico de Internet. Los servicios y la base de datos viven en subredes privadas.
- **La base de datos no tiene ruta a Internet**, ni de entrada ni de salida, y además está configurada con `PubliclyAccessible = false`.
- **S3 Gateway Endpoint:** el tráfico hacia S3 no sale a Internet. Su política solo permite el bucket de evidencias y los repositorios de paquetes de Amazon Linux.
- **Decisión de costo (opcional):** sin NAT Gateway, la EC2 App puede ir en la subred pública, pero sin ninguna regla de entrada desde Internet. Se controla con el parámetro `CreateNatGateway`.

## 3. Security Groups encadenados

Las reglas entre capas apuntan a **otro Security Group, no a direcciones IP**. Así solo una instancia del grupo anterior puede iniciar la conexión, aunque cambien las IP.

| SG | Entrada | Origen | Salida |
|---|---|---|---|
| `sg-gateway` | TCP 8443 (HTTPS; el 80 no se usa) | 0.0.0.0/0 | 8081-8083 hacia `sg-app`; 443 a Internet (paquetes, SSM, CloudWatch) |
| `sg-gateway` | TCP 22 | Solo la IP del equipo /32 (opcional; por defecto **cerrado**) | |
| `sg-app` | TCP 8081-8083 | **Solo `sg-gateway`** | 5432 hacia `sg-rds`; 443 (SQS, SSM, CloudWatch, S3) |
| `sg-rds` | TCP 5432 | **Solo `sg-app`** | **Ninguna** |

El acceso administrativo a las instancias se hace con **AWS Systems Manager Session Manager**: no hay puerto 22 abierto ni llaves `.pem` que repartir, y cada sesión queda registrada en CloudTrail.

## 4. IAM de privilegio mínimo

### 4.1 Aplicación: rol de instancia, cero access keys
La EC2 App usa el rol `nubetransfer-app-role` mediante un *instance profile*. El AWS SDK obtiene credenciales **temporales y rotadas automáticamente** desde el servicio de metadatos. Las access keys no existen en el código, en `.env` ni en la imagen Docker. El servicio de metadatos exige **IMDSv2** (token de sesión), lo que mitiga ataques SSRF que intenten robar credenciales.

Política del rol (`infra/iam/nubetransfer-app-policy.json`). Cada permiso va sobre un ARN concreto:

| Permiso | Recurso | Quién lo usa |
|---|---|---|
| `sqs:SendMessage`, `sqs:GetQueueUrl` | cola `transferencias-eventos` | transferencias-service (outbox) |
| `sqs:ReceiveMessage`, `DeleteMessage`, `ChangeMessageVisibility`, `GetQueueAttributes` | la misma cola | auditoria-service |
| `ssm:GetParameter(s)`, `GetParametersByPath` | `parameter/nubetransfer/*` | script de arranque que carga secretos |
| `kms:Decrypt` | llaves KMS, **solo cuando la llamada viene de SSM** (`kms:ViaService`) | descifrar SecureString |
| `logs:CreateLogStream`, `PutLogEvents` | log groups `/nubetransfer/*` | driver awslogs de Docker |
| `s3:PutObject` | solo `nubetransfer-evidencias-*/evidencias/*` | subir evidencias |
| `AmazonSSMManagedInstanceCore` (administrada) | | Session Manager |

**Lo que el rol no puede hacer** (verificado con `pruebas-iam-desde-ec2.sh`): listar buckets, leer del bucket o escribir fuera de `evidencias/`, borrar o purgar la cola, leer parámetros de otro proyecto, escribir parámetros, crear usuarios IAM, lanzar instancias o consultar RDS.

La EC2 Gateway tiene un rol aparte, aún más acotado: solo Session Manager y escribir su propio log group.

### 4.2 Personas: un usuario por integrante, MFA obligatorio
Nadie usa el usuario raíz, que queda protegido con MFA. Cada integrante tiene su usuario IAM, dentro de un grupo con permisos según su rol (`infra/iam/equipo/`):

| Grupo | Integrante | Permisos |
|---|---|---|
| nubetransfer-security | Javier | Administrador (despliega la infraestructura) |
| nubetransfer-backend | Ian | Session Manager solo a instancias con etiqueta `Project=nubetransfer`, lectura de logs, ver colas y DLQ, subir evidencias |
| nubetransfer-database | Felipe | Ver RDS, crear snapshots de `nubetransfer-db`, logs de BD, Session Manager, respaldos en `respaldos/` |
| nubetransfer-pm | Vicente | Solo lectura, costos y presupuestos, subir evidencias e informe |

A todos los grupos se adjunta una política que **niega toda acción sin MFA**, salvo configurar el propio MFA, y que niega operar fuera de `us-east-1`. Además hay una política de contraseñas (mínimo 12 caracteres, con complejidad y sin reutilización) y una alerta de presupuesto.

## 5. Gestión de secretos

| Secreto | Dónde vive | Cómo llega a la aplicación |
|---|---|---|
| Contraseña maestra de RDS | SSM `/nubetransfer/db/master/password` (SecureString, KMS) | CloudFormation la resuelve con `{{resolve:ssm-secure:...}}`: nunca aparece en la plantilla |
| Contraseñas por servicio (`cuentas_app`, `transferencias_app`, `auditoria_app`) | SSM `/nubetransfer/db/<servicio>/password` | `cargar-secretos.sh` las lee con el rol de la instancia y genera `/opt/nubetransfer/.env.aws` con permisos 600; Docker Compose lo usa como `env_file` |
| Token interno entre servicios | SSM `/nubetransfer/internal/token` | Igual; Nginx borra cualquier `X-Internal-Token` que venga desde Internet |

- Las contraseñas se generan al azar (32 caracteres) con un script y **ninguna persona las conoce ni las escribe**.
- En el repositorio, `.gitignore` excluye `.env`, `*.pem` y credenciales, y `.env.example` no tiene valores.
- **gitleaks** revisa todo el historial en cada push y PR (GitHub Actions), con reglas propias para URLs JDBC con contraseña y `spring.datasource.password` literal.
- Si se filtra un secreto: se rota el parámetro en SSM, se vuelve a correr `crear-usuarios-bd.sh` (que sincroniza la contraseña en PostgreSQL) y `cargar-secretos.sh`, y se reinician los contenedores. La causa se corrige en el repositorio.

## 6. Acceso a la base de datos

- **RDS PostgreSQL 16**, `db.t3.micro`, en subredes privadas sin ruta a Internet, `PubliclyAccessible = false`, alcanzable **solo desde `sg-app`** por el puerto 5432.
- **Cifrado en reposo** (KMS `aws/rds`) y conexiones con `sslmode=require` (**cifrado en tránsito**).
- **Backups automáticos** (1 día) y snapshot final al eliminar el stack.
- **Un usuario por servicio**, dueño únicamente de su esquema (`db/seguridad/usuarios-por-servicio.sql`). Se revoca `CONNECT` y el esquema `public` a `PUBLIC`. Así la regla de **persistencia separada** de la pauta **la impone la base de datos**: `transferencias_app` recibe `permission denied` si intenta leer o modificar `cuentas.cuenta` (`prueba-aislamiento.sql`).
- El usuario maestro `nubeadmin` solo se usa para administrar y su contraseña está en SSM.

## 7. Protección en el gateway y la aplicación

Nginx (`gateway/nginx.conf`) es el **punto de entrada único** que pide la pauta. Además:

- **Bloquea `/internal/**`** con 403. Es insensible a mayúsculas y funciona después de normalizar la ruta, así que `/cuentas/../internal/x` también cae. Los endpoints internos de débito, crédito y reversa solo los llama el orquestador dentro de la red de Docker.
- **No expone** `/actuator`, Swagger ni rutas desconocidas (404). El actuator del Circuit Breaker se publica en `/admin/...` solo para la IP del equipo.
- Limita los **métodos HTTP** por ruta (por ejemplo, `DELETE` devuelve 403) y el **tamaño del cuerpo** (16 KB).
- Aplica **rate limit** de 10 peticiones por segundo por IP en `/transferencias` (429 con JSON).
- Agrega **cabeceras de seguridad** (`X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Cache-Control: no-store`) y oculta la versión del servidor.
- Genera o propaga el **`X-Correlation-Id`** para seguir cada petición en todos los logs.

En los servicios: validación con Bean Validation, montos como `BigDecimal`/`NUMERIC(15,2)`, errores en un formato uniforme sin stack traces, y contenedores con sistema de archivos de solo lectura y `no-new-privileges`.

## 8. Otros servicios

| Servicio | Controles |
|---|---|
| S3 `nubetransfer-evidencias-<cuenta>` | Bloqueo total de acceso público, propietario forzado (sin ACL), cifrado SSE-S3, versionado, expiración de versiones antiguas a 30 días, política que **niega conexiones sin TLS** |
| SQS `transferencias-eventos` + DLQ | Cifrado SSE-SQS, DLQ con `maxReceiveCount = 3`, política que niega conexiones sin TLS, acceso solo con el rol |
| EBS | Volúmenes raíz cifrados |

## 9. Registro de eventos y evidencia

- **CloudWatch Logs:** un grupo por componente (`/nubetransfer/gateway`, `cuentas-service`, `transferencias-service`, `auditoria-service`) con retención de 7 días. Los logs del gateway y de los servicios van en JSON con `correlationId`, `transferId` y `estado`.
- **Consultas guardadas de Logs Insights:** (1) la Saga completa de una transferencia por `transferId`, (2) el recorrido de una petición por `correlationId` a través de todos los servicios, (3) los intentos bloqueados a `/internal`, (4) los errores por servicio, (5) las transiciones del Circuit Breaker y (6) los códigos HTTP del gateway.
- **CloudTrail** (historial de eventos): quién creó o modificó recursos (por ejemplo, reglas de Security Groups) y las sesiones de Session Manager.
- **RDS** exporta su log de PostgreSQL a CloudWatch.

**Evidencias generadas** (`05-pruebas-seguridad.sh`, guardadas en S3): subredes y tablas de rutas, SG encadenados, 403 en `/internal`, cabeceras del gateway, rutas no expuestas, puertos 8081-8083 y 5432 cerrados desde Internet con RDS resolviendo a una IP privada, RDS no pública y cifrada, S3 privado y cifrado, parámetros SSM (solo nombres), rol IAM y su política, IMDSv2 activo, cifrado de SQS y DLQ, retención de logs y CloudTrail. Se complementa con capturas de consola, el resultado de `pruebas-iam-desde-ec2.sh` y el reporte limpio de gitleaks.

## 10. Riesgos restantes y mejoras posibles

| Riesgo | Mitigación actual | Mejora si fuera productivo |
|---|---|---|
| Tráfico cliente-gateway en HTTP | Datos ficticios, solo para demostración | Certificado ACM con ALB o CloudFront, y HTTPS obligatorio |
| Sin autenticación de usuarios finales | Fuera de alcance según la pauta | Amazon Cognito u OAuth2 con JWT validado en el gateway |
| Tráfico entre gateway y servicios sin TLS dentro de la VPC | Aislado por SG y subred privada | TLS interno o service mesh |
| Una sola AZ para EC2 y RDS | La pauta no exige alta disponibilidad | Multi-AZ y Auto Scaling |
| Rotación manual de secretos | Procedimiento documentado | AWS Secrets Manager con rotación automática |
| Cualquiera con la URL puede llamar a la API | Rate limit y validación | AWS WAF y API keys |
