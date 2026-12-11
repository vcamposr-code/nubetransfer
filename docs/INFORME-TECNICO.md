---
title: "NubeTransfer: transferencias bancarias simuladas en AWS con Saga y microservicios"
subtitle: "Proyecto Final · Cloud Banking Lab · Computación en la Nube · UTEM"
author: "Equipo Dijkstra: Vicente Campos, Ian Tseng, Felipe Poblete, Javier Guerra"
date: "11 de diciembre de 2026"
lang: es
---

**Repositorio:** https://github.com/vcamposr-code/nubetransfer · **Demo en AWS:** http://100.56.242.176/

# 1. Integrantes y roles

| Integrante | Rol | Responsabilidad principal |
|---|---|---|
| Vicente Campos | Project Manager | Planificación, tablero de avances, riesgos, integración, consolidación del informe y control de entregables |
| Ian Tseng | Backend Developer | Endpoints REST, lógica de transferencias, Saga, Circuit Breaker, outbox y pruebas funcionales |
| Felipe Poblete | Database Engineer | Modelo relacional, esquemas por servicio, transacciones locales, integridad de saldos, idempotencia y respaldos |
| Javier Guerra | Cloud Security Engineer | Red, IAM de privilegio mínimo, Security Groups, secretos, gateway, registros y evidencia de controles |

# 2. Problema

Una transferencia bancaria toca dos cuentas: se debita una y se acredita otra. Si ambas cuentas viven en el mismo servicio basta una transacción de base de datos, pero en una arquitectura de microservicios cada servicio tiene su propia base y no existe una transacción que abarque a todos. Además la red falla: un servicio puede caerse, responder tarde o recibir la misma solicitud dos veces.

El objetivo es construir un sistema de transferencias entre cuentas ficticias que **nunca pierda ni duplique dinero** aunque haya fallas, desplegado en AWS con controles de seguridad verificables.

# 3. Alcance

**Incluye:** creación de cuentas y consulta de saldo; transferencias con estado e historial; rechazo por fondos insuficientes; idempotencia ante duplicados; compensación cuando el crédito falla; Circuit Breaker, timeout y retry; eventos en Amazon SQS consumidos por auditoría; logs con `correlationId` en CloudWatch; despliegue reproducible con CloudFormation; frontend web simple.

**No incluye (la pauta no lo exige):** autenticación de usuarios finales, HTTPS con dominio propio, alta disponibilidad multi-AZ de la aplicación, Kubernetes o Kafka. Todos los montos y titulares son ficticios.

# 4. Arquitectura

![Arquitectura en AWS (us-east-1)](diagramas/arquitectura-aws.png)

| Componente | Tecnología | Ubicación |
|---|---|---|
| Gateway | Nginx 1.27 en Docker | EC2 t3.micro, subred pública (única entrada) |
| Frontend | Página HTML y JavaScript simple (`frontend/index.html`), servida por Nginx en `/` | Mismo gateway |
| cuentas-service, transferencias-service, auditoria-service | Java 11, Spring Boot 2.7, Docker Compose | EC2 c7i-flex.large (4 GB), subred privada |
| Base de datos | RDS PostgreSQL 16, cifrada, sin acceso público | Subredes privadas sin ruta a Internet |
| Mensajería | Amazon SQS + cola de mensajes fallidos (DLQ), cifradas | Servicio administrado |
| Logs | CloudWatch Logs (4 grupos, 7 días, 6 consultas guardadas) | Servicio administrado |
| Secretos | SSM Parameter Store (SecureString con KMS) | Servicio administrado |
| Evidencias | S3 privado con versionado | Servicio administrado |
| Infraestructura como código | CloudFormation (`infra/cloudformation/nubetransfer-infra.yaml`) | |

## 4.1 Red

La VPC usa **10.0.0.0/26** (64 direcciones) dividida en **4 subredes /28** de 16 direcciones (11 utilizables, porque AWS reserva 5 por subred). /28 es el mínimo que permite AWS. Solo necesitamos 4 subredes y pocas IP: en total se usan unas 6 (2 EC2, el NAT Gateway y la RDS).

| Subred | CIDR | AZ | Contiene | Ruta 0.0.0.0/0 |
|---|---|---|---|---|
| Pública | 10.0.0.0/28 | a | EC2 Gateway, NAT Gateway | Internet Gateway |
| Privada app | 10.0.0.16/28 | a | EC2 App | NAT Gateway (solo salida) |
| Privada BD A | 10.0.0.32/28 | a | RDS PostgreSQL | Ninguna |
| Privada BD B | 10.0.0.48/28 | b | Requisito de RDS (grupo de subredes en 2 AZ) | Ninguna |

**Para qué sirve el NAT Gateway:** la EC2 App no tiene IP pública, así que nadie desde Internet puede iniciar una conexión hacia ella. Pero la app sí necesita *salir* para hablar con SQS, SSM, CloudWatch y descargar imágenes Docker. El NAT Gateway, ubicado en la subred pública, le presta su salida: deja pasar las respuestas a conexiones que la app inició y bloquea cualquier conexión que venga de fuera. Las subredes de base de datos no pasan por el NAT: no tienen salida a Internet en ninguna dirección.

# 5. Modelo de datos

![Modelo relacional (un esquema por servicio)](diagramas/modelo-datos.png)

Cada servicio es dueño de su esquema y de un usuario de base de datos que solo puede tocar ese esquema. No hay claves foráneas entre esquemas: los servicios se comunican solo por API o por eventos.

| Esquema | Tablas | Reglas clave |
|---|---|---|
| `cuentas` | `cuenta`, `movimiento` | `CHECK (saldo >= 0)`; `UNIQUE (operacion_id)` en movimiento para que un débito, crédito o reversa nunca se aplique dos veces |
| `transferencias` | `transferencia`, `transferencia_historial`, `outbox_evento` | `UNIQUE (idempotency_key)` con hash del cuerpo; cada cambio de estado queda en el historial; el evento se guarda en la misma transacción que el estado (outbox) |
| `auditoria` | `evento_procesado` | `event_id` como clave primaria: un evento repetido de SQS se registra una sola vez |

El débito es una sola sentencia atómica: `UPDATE cuenta SET saldo = saldo - :monto WHERE id = :id AND saldo >= :monto AND estado = 'ACTIVA'`. Si no afecta filas, no hay fondos y no se mueve dinero.

# 6. Endpoints

Todos se consumen por el gateway (`http://<IP pública>`).

| Método y ruta | Descripción | Respuestas |
|---|---|---|
| `POST /cuentas` | Crea una cuenta `{ "titular", "saldoInicial" }` | 201, 400 |
| `GET /cuentas/{id}`, `/saldo`, `/movimientos` | Datos, saldo y movimientos | 200, 404 |
| `POST /transferencias` con cabecera `Idempotency-Key` | `{ "origenId", "destinoId", "monto" }` | 201 completada o compensada, 200 duplicado, 202 en verificación, 400, 404, 409, 422, 503 |
| `GET /transferencias/{id}` y `/historial` | Estado y pasos de la Saga | 200, 404 |
| `GET /transferencias?cuentaId=` | Transferencias de una cuenta | 200 |
| `GET /auditoria/eventos` | Eventos recibidos desde SQS | 200 |
| `GET /` | Frontend web | 200 |

Los endpoints `/internal/**` (débito, crédito, reversa y consulta de operaciones) solo los usa el orquestador dentro de la VPC: el gateway responde 403 si alguien los pide desde fuera, y además exigen un token interno que vive en SSM.

Todos los errores responden JSON con `codigo`, `mensaje`, `path` y `correlationId`.

# 7. Flujo Saga

Saga **orquestada**: transferencias-service dirige cada paso y guarda el estado en su base.

| Estado actual | Evento | Estado siguiente |
|---|---|---|
| CREADA | Débito aplicado | DEBITADA |
| CREADA | Fondos insuficientes o cuenta inexistente | RECHAZADA (final) |
| DEBITADA | Crédito aplicado | COMPLETADA (final) |
| DEBITADA | Crédito falla de forma definitiva | COMPENSANDO |
| COMPENSANDO | Reversa aplicada en el origen | COMPENSADA (final) |
| DEBITADA | Timeout ambiguo del crédito | EN_VERIFICACION |
| EN_VERIFICACION | El crédito sí se aplicó / no se aplicó | COMPLETADA / reintenta el crédito |

1. **Débito** en la cuenta origen con `operacionId = {transferId}-D`. Si no hay fondos: `RECHAZADA` (nada que compensar), HTTP 422.
2. **Crédito** en la cuenta destino con `{transferId}-C`. Si se aplica: `COMPLETADA`, HTTP 201.
3. Si el crédito falla de forma definitiva (por ejemplo, cuenta destino bloqueada), se ejecuta la **reversa** `{transferId}-R` sobre el origen: `COMPENSADA`.
4. Si el crédito da timeout, no se compensa a ciegas: la transferencia queda `EN_VERIFICACION` y un job consulta si la operación `-C` se aplicó antes de decidir.
5. Si cuentas-service está caído, la transferencia queda `CREADA` y el **job de recuperación** (cada 15 s) la termina cuando el servicio vuelve.

**Resiliencia (Resilience4j):** timeout de conexión 1 s y de lectura 2 s; retry de 3 intentos con backoff (200 ms, 400 ms) solo ante timeout o 5xx; Circuit Breaker con ventana de 10 llamadas, se abre con 50 % de fallas, queda abierto 10 s y prueba con 3 llamadas en semiabierto. Un rechazo de negocio (422) no cuenta como falla.

**Eventos:** cada cambio final se guarda en `outbox_evento` en la misma transacción. Un publicador envía los pendientes a SQS cada 2 s; auditoría los consume y descarta duplicados por `eventId`. Si un mensaje falla 3 veces, pasa a la DLQ.

# 8. Controles de seguridad

| Control | Cómo se implementó |
|---|---|
| Una sola entrada pública | Solo la EC2 Gateway tiene IP pública; app y BD en subredes privadas |
| Security Groups encadenados | `sg-gateway` (80/443 desde Internet) → `sg-app` (8081-8083 solo desde `sg-gateway`) → `sg-rds` (5432 solo desde `sg-app`). Las reglas apuntan a grupos, no a IP |
| Sin SSH | Puerto 22 cerrado; administración con Session Manager, cada sesión queda en CloudTrail |
| IAM de privilegio mínimo | La EC2 App usa un rol con permisos sobre ARN concretos (su cola, sus parámetros, sus logs, un prefijo del bucket). Sin access keys; IMDSv2 obligatorio |
| Personas | Un usuario IAM por integrante, grupos por rol, MFA obligatorio y bloqueo fuera de us-east-1 |
| Secretos | Contraseñas aleatorias en Parameter Store (SecureString, KMS); un usuario de BD por servicio; nada en el repo ni en las imágenes |
| Gateway | `/internal/**` → 403, solo métodos permitidos, rate limit (429), límite de tamaño, cabeceras de seguridad, `/admin` solo desde la IP del equipo, errores en JSON |
| Cifrado | RDS, SQS, S3 y discos EBS cifrados; conexión a RDS con TLS (`sslmode=require`) |
| Trazabilidad | `X-Correlation-Id` en cada respuesta y en los logs JSON de todos los servicios, centralizados en CloudWatch |
| Repositorio | `.gitignore` de secretos y gitleaks en cada push con GitHub Actions |

El detalle completo está en `docs/seguridad/seccion-informe-seguridad.md`.

# 9. Pruebas

Las pruebas se hicieron con una **colección Postman** (`tests/postman/`) que se puede correr completa en el Runner o con newman. Cada ejecución crea cuentas nuevas, así que es repetible. Las respuestas se validan automáticamente (código HTTP, código de error, estados, saldos).

| Caso | Resultado esperado | Resultado |
|---|---|---|
| Transferencia exitosa de 10.000 | 201 COMPLETADA; origen −10.000, destino +10.000; historial CREADA → DEBITADA → COMPLETADA | OK |
| Evento en auditoría | `TransferenciaCompletada` registrada vía SQS | OK |
| Fondos insuficientes | 422 `FONDOS_INSUFICIENTES`, saldo intacto | OK |
| Misma cuenta origen y destino | 422 `MISMA_CUENTA` | OK |
| Monto negativo / sin `Idempotency-Key` | 400 | OK |
| Cuenta o transferencia inexistente | 404 | OK |
| Cuenta destino bloqueada | 201 COMPENSADA, débito y reversa, saldo origen intacto | OK |
| Duplicado (misma clave) | 200, misma transferencia, `Idempotent-Replayed: true`, un solo débito | OK |
| Misma clave con otro monto | 409 `IDEMPOTENCY_KEY_REUTILIZADA` | OK |
| `/internal` desde fuera, método DELETE, ruta inexistente | 403, 403, 404 en JSON | OK |
| cuentas-service caído | 503 `SERVICIO_NO_DISPONIBLE`; el circuito pasa a OPEN y rechaza en milisegundos | OK |
| Recuperación | Al volver cuentas-service, el circuito vuelve a CLOSED y el job completa la transferencia pendiente | OK |

Resultado en el entorno local: 39 requests y 127 pruebas automáticas en verde (`tests/postman/resultado-local*.txt`). Los mismos casos se pueden probar desde el **frontend** (`http://<IP pública>/`): botones de caso rápido para transferencia exitosa, fondos insuficientes y cuenta bloqueada, un botón para reenviar la misma transferencia (duplicado), la línea de tiempo de la Saga y la tabla de auditoría. Además hay pruebas unitarias del orquestador (`mvn test`), scripts bash por escenario (`tests/demo/`) y el script `05-pruebas-seguridad.sh`, que verifica en AWS que los puertos internos están cerrados, que la RDS no es accesible desde Internet y que el rol IAM no puede hacer más de lo permitido.

## 9.1 Prueba de carga (transferencias simultáneas)

El script `tests/carga/prueba-carga.py` lanza ráfagas de N transferencias **exactamente al mismo tiempo** entre 20 cuentas de prueba, más un 10 % de duplicados con la misma `Idempotency-Key`, y al final verifica que la suma de los saldos no cambió y que ningún saldo quedó negativo.

Resultados en AWS (EC2 App c7i-flex.large de 4 GB, RDS db.t3.micro), directo a los servicios dentro de la VPC:

| Ráfaga simultánea | Completadas | Errores 5xx | Dinero cuadra |
|---|---|---|---|
| 100 (+10 duplicadas) | 100 | 0 | Sí |
| 500 (+50 duplicadas) | 500 | 0 | Sí |
| 1000 (+100 duplicadas) | 1000 | 0 | Sí |
| 2000 (+200 duplicadas) | 2000 | 0 | Sí (16,9 s en total, p95 < 15 s) |

Durante la ráfaga de 2000 la EC2 App usó 1,7 GB de sus 4 GB (en reposo, 1 GB). El contenedor más cargado, transferencias, llegó a 560 MB de su límite de 900 MB. Los ~7000 eventos generados se publicaron en SQS y auditoría los procesó todos en unos 10 minutos, sin perder ninguno.

Los duplicados siempre devolvieron la transferencia original (200) sin mover dinero dos veces.

**Carrera por el saldo:** una cuenta con saldo 50 recibe hasta 2000 transferencias de 1 al mismo tiempo (probado en AWS). Pasan exactamente 50, se rechazan 950 con 422 y el saldo final queda en 0: nunca negativo, gracias al débito atómico (`UPDATE ... WHERE saldo >= monto`).

**Por el gateway**, una ráfaga de 200 desde una misma IP deja pasar unas 20 y responde 429 al resto: es el rate limit de Nginx (10 por segundo por IP, ráfaga de 20), que protege al backend para que nadie lo sature desde Internet. No es una caída: no hay errores 5xx y el dinero cuadra.

En local se probó además una ráfaga de 4000 conexiones al mismo tiempo: ahí el límite pasa a ser la cantidad de conexiones que acepta Tomcat y parte de las solicitudes se cortan sin respuesta, pero ninguna transferencia queda a medias y el dinero sigue cuadrando.

# 10. Evidencias

Despliegue final (11 de diciembre): gateway en `http://100.56.242.176`, VPC 10.0.0.0/26 con 4 subredes /28, EC2 App en 10.0.0.20. Evidencias en texto generadas sobre ese despliegue (guardadas en el bucket S3 privado, ruta `evidencias/2026-12-11/`; no se suben al repositorio):

| Archivo | Qué demuestra |
|---|---|
| `informe/01-saldos-antes-despues.txt` | Saldos antes y después: 100.000 → 90.000 y 50.000 → 60.000 |
| `informe/02-transferencia-compensada.txt` | Cuenta destino bloqueada: CREADA → DEBITADA → COMPENSANDO → COMPENSADA, con DEBITO y REVERSA y saldo origen intacto |
| `informe/03-evento-sqs-auditoria.txt` | Eventos TransferenciaCompletada y TransferenciaCompensada recibidos por auditoría vía SQS |
| `informe/04-cloudwatch-correlationid.txt` | Un mismo `correlationId` seguido en CloudWatch por gateway, transferencias, cuentas y auditoría |
| `postman/`, `carga/`, `seguridad/` (15 chequeos) | Resultados de Postman (84/84), prueba de carga y controles de seguridad |

Capturas del hito del 4 de diciembre:

![Transferencia exitosa](capturas/c2-transferencia-exitosa.png){width=80%}

![Rechazo por fondos insuficientes (422)](capturas/c3a-rechazo-422.png){width=60%}

![Duplicado idempotente (200)](capturas/c4a-duplicado-200.png){width=60%}

![Circuit Breaker abierto y recuperación](capturas/c4b-circuit-breaker.png){width=60%}

El paquete completo (salidas de `05-pruebas-seguridad.sh`, consultas SQL de saldos, eventos y logs de CloudWatch) queda en el bucket S3 privado de evidencias.

# 11. Costos por servicio

Estimación en us-east-1 con todo encendido:

| Servicio | Aprox. por día |
|---|---|
| EC2 App c7i-flex.large | 2,04 USD |
| NAT Gateway | 1,10 USD + tráfico |
| RDS db.t3.micro | 0,45 USD |
| 2 IP públicas | 0,24 USD |
| EC2 Gateway t3.micro | 0,25 USD |
| S3, SQS, SSM, CloudWatch | centavos |
| **Total** | **~4,1 USD/día** |

Apagando EC2 y RDS fuera de las sesiones de trabajo (`07-apagar-encender.sh`) y borrando todo al final, el proyecto completo cuesta entre 15 y 25 USD de créditos. Una alerta de presupuesto avisa por correo si se supera el límite.

# 12. Dificultades

- **AWS Academy Learner Lab no permite crear roles IAM propios.** Se usó una cuenta normal con créditos para poder demostrar privilegio mínimo real.
- **Tipos de instancia del plan gratuito.** t3.medium no estaba permitido. Primero se usó m7i-flex.large (8 GB) y luego se bajó a c7i-flex.large (4 GB): los 3 servicios usan ~2,5 GB y cada contenedor tiene límite de memoria.
- **PostgreSQL 15 obsoleto para instancias nuevas de RDS.** Se usó la versión 16; el cliente `pg_dump` 15 de la EC2 no puede respaldar un servidor 16, así que los respaldos se hacen con snapshots.
- **La IP pública del gateway cambia al encender.** Se resolvió con una variable `baseUrl` en Postman en vez de pagar una IP elástica.
- **Tamaño de la red.** La primera versión usaba una VPC /16, mucho más grande de lo necesario. Se redujo a /26 con subredes /28 (el mínimo de AWS) y se redesplegó con CloudFormation sin cambios en el código.
- **Timeout ambiguo del crédito.** Un timeout no dice si el crédito se aplicó; compensar a ciegas podía duplicar dinero. Se agregó el estado `EN_VERIFICACION` y la consulta por `operacionId` antes de decidir.

# 13. Conclusiones

- La Saga orquestada con operaciones idempotentes (`operacionId` único) permite reintentar sin miedo: en todas las pruebas el dinero total se conserva y ninguna operación se aplica dos veces.
- El Circuit Breaker evita que la caída de un servicio arrastre a los demás: con cuentas-service caído, las transferencias se rechazan en milisegundos con un 503 claro y se completan solas cuando el servicio vuelve.
- El patrón outbox más la deduplicación en auditoría garantizan que cada evento quede registrado exactamente una vez aunque SQS lo entregue dos veces.
- La seguridad se apoya en capas simples y verificables: una sola entrada pública, grupos de seguridad encadenados, roles sin access keys y secretos fuera del código.
- Toda la infraestructura se crea y se borra con una plantilla y scripts numerados, lo que hizo posible corregir la red y redesplegar en minutos.
