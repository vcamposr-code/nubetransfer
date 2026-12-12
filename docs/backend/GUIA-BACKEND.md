# Backend NubeTransfer: guía paso a paso

Para: Javier (cubriendo el rol de Ian, Backend Developer). Entrega: viernes 4 de diciembre.

Este paquete trae los 3 microservicios terminados y probados en local con Docker:

| Escenario de la demo | Estado |
|---|---|
| 1. Transferencia exitosa | Funciona |
| 2. Rechazada por fondos (422) | Funciona |
| 3. Duplicado idempotente (misma Idempotency-Key) | Funciona |
| 4. Compensada (cuenta destino bloqueada) | Funciona |
| 5. Circuit Breaker abierto, cerrado y recuperación por el job | Funciona |
| 6. Evento en SQS, auditoría y duplicado ignorado | Funciona (en local con ElasticMQ; en AWS usa la cola real) |
| Extra: timeout ambiguo (el crédito tarda pero sí se aplica) | Funciona |

---

## 0. Qué hay en el zip y dónde va

Descomprime el zip **en la raíz del repo** `nubetransfer` (donde ya están `infra/`, `gateway/`, `db/seguridad/`...). No pisa nada de seguridad: solo agrega archivos nuevos.

```
nubetransfer/
├── docker-compose.yml           # LOCAL: postgres + elasticmq + 3 servicios + nginx (http://localhost:8080)
├── docker-compose.aws.yml       # EC2: usa RDS, SQS real, secretos de .env.aws y logs a CloudWatch
├── gateway/nginx.local.conf     # copia del nginx de seguridad apuntando a los contenedores (solo local)
├── db/local/                    # usuarios/esquemas y cola SQS falsa para el entorno local
├── db/consultas/                # consultas de evidencia y prueba de concurrencia (Felipe)
├── db/modelo-er.dbml            # modelo para dbdiagram.io (Felipe)
├── services/
│   ├── pom.xml                  # compila los 3 de una vez: mvn -f services/pom.xml package
│   ├── cuentas-service/         # puerto 8081, esquema cuentas
│   ├── transferencias-service/  # puerto 8082, esquema transferencias (Saga, Circuit Breaker, outbox)
│   └── auditoria-service/       # puerto 8083, esquema auditoria (consumidor SQS)
├── tests/
│   ├── postman/NubeTransfer.postman_collection.json
│   └── demo/                    # scripts de los escenarios
└── docs/backend/
    └── GUIA-BACKEND.md          # este archivo
```

> Ojo: las rutas por el gateway son **`http://IP/cuentas/...`**, **`/transferencias/...`** y **`/auditoria/...`**. No llevan `/api` (el documento de instrucciones de Ian decía `/api`, pero el Nginx desplegado no usa ese prefijo).

---

## 1. Subir el código a GitHub (desde tu PC, 5 minutos)

Necesitas Git instalado. En Windows usa **Git Bash**.

```bash
git clone https://github.com/vcamposr-code/nubetransfer.git
cd nubetransfer
git checkout -b feat/backend-servicios
# descomprime aqui el zip backend-nubetransfer.zip (que quede services/ al lado de infra/)
unzip -o ~/Downloads/backend-nubetransfer.zip -d .
git add .
git commit -m "Backend: cuentas, transferencias (Saga + Circuit Breaker) y auditoria (SQS)"
git push -u origin feat/backend-servicios
```

Luego en GitHub abre el Pull Request de `feat/backend-servicios` hacia `main` y haz merge. El workflow de gitleaks debe salir en verde (ya lo probé con la misma configuración: *no leaks found*). Saca captura del run en verde.

Si GitHub te pide contraseña al hacer push, usa un **token personal** (GitHub → Settings → Developer settings → Personal access tokens), no tu contraseña.

**Alternativa sin Git:** en la página del repo, *Add file → Upload files* y arrastra las carpetas del zip. Funciona, pero con Git queda mejor historial.

---

## 2. Desplegar en la EC2 App (Session Manager, 10-15 minutos)

1. Enciende las máquinas si están apagadas (`07-apagar-encender.sh` en CloudShell) y anota la **IP pública del gateway**.
2. Consola AWS → **EC2 → Instancias → nubetransfer-app → Conectar → Session Manager → Conectar**.
3. En la terminal del navegador, una línea a la vez:

```bash
sudo su - ec2-user
cd ~
# primera vez (pide usuario de GitHub y un token de SOLO LECTURA como contraseña; no lo guardes en la máquina):
git clone https://github.com/vcamposr-code/nubetransfer.git nubetransfer
# si ya estaba clonado:  cd ~/nubetransfer && git pull
cd ~/nubetransfer

/opt/nubetransfer/cargar-secretos.sh        # crea /opt/nubetransfer/.env.aws desde SSM (no lo imprimas)
docker compose --env-file /opt/nubetransfer/.env.aws -f docker-compose.aws.yml up -d --build
```

La primera vez tarda **5 a 10 minutos**: Docker descarga Maven y compila los 3 servicios dentro de la máquina (no hay que instalar nada). Las siguientes veces es mucho más rápido.

4. Revisa que estén arriba (espera ~1 minuto después del build):

```bash
docker ps                                   # 3 contenedores "Up"
curl -s localhost:8081/actuator/health      # {"status":"UP",...}
curl -s localhost:8082/actuator/health
curl -s localhost:8083/actuator/health
curl -s localhost:8081/cuentas/1/saldo      # {"cuentaId":1,"saldo":100000.00,...}
```

Al arrancar, **Flyway crea solo las tablas y las 4 cuentas demo** en el esquema de cada servicio (usa los usuarios `cuentas_app`, `transferencias_app` y `auditoria_app` que ya creaste con `crear-usuarios-bd.sh`). El aviso *"Flyway upgrade recommended: PostgreSQL 16"* es normal y no afecta.

Cuentas demo: **1 = Demo A (100.000)**, **2 = Demo B (50.000)**, **3 = Demo C (1.000)**, **4 = Demo D (BLOQUEADA)**.

---

## 3. Probar los escenarios 1 a 4 (desde tu PC)

**Opción A, script (Git Bash):**

```bash
bash tests/demo/escenarios-1-a-4.sh IP_DEL_GATEWAY
```

**Opción B, Postman:** *Import* → `tests/postman/NubeTransfer.postman_collection.json` y el entorno `tests/postman/NubeTransfer-AWS.postman_environment.json`. En el entorno, cambia `baseUrl` por `http://<IP del gateway>`. Luego *Run collection* con las carpetas 0 a 3 (éxitos, fallas e idempotencia): todas las pruebas deben quedar en verde. La carpeta 4 (circuit breaker) se corre a mano siguiendo su descripción. Captura el resultado del Runner.

Qué debe salir:

| Escenario | Respuesta esperada |
|---|---|
| 1. A→B 10.000 | **201**, `"estado":"COMPLETADA"`; A baja a 90.000 y B sube a 60.000 |
| 2. C→A 50.000 | **422**, `"codigo":"FONDOS_INSUFICIENTES"`; saldo de C intacto |
| 3. Repetir el 1 con la misma clave | **200**, misma transferencia, cabecera `Idempotent-Replayed: true`, un solo débito en `/cuentas/1/movimientos` |
| 4. A→D 5.000 | **201**, `"estado":"COMPENSADA"`; saldo de A igual al de antes; historial CREADA→DEBITADA→COMPENSANDO→COMPENSADA |
| `/internal/...` desde fuera | **403** (lo bloquea Nginx) |

---

## 4. Escenario 5: Circuit Breaker (en la EC2, Session Manager)

```bash
cd ~/nubetransfer
bash tests/demo/escenario-5-circuit-breaker.sh
```

El script hace todo y muestra:
1. Circuito `CLOSED`.
2. Detiene `cuentas-service` y envía 3 transferencias: responden **503 SERVICIO_NO_DISPONIBLE** y quedan `CREADA`.
3. Circuito `OPEN` (las llamadas se rechazan al instante, sin esperar timeouts).
4. Levanta `cuentas-service` y espera 45 s.
5. Circuito de nuevo `CLOSED`, con las transiciones `CLOSED_TO_OPEN → OPEN_TO_HALF_OPEN → HALF_OPEN_TO_CLOSED`.
6. Las 3 transferencias atascadas quedan **COMPLETADA**: las terminó el job de recuperación (cada 15 s).

Captura esa salida completa: es la evidencia del escenario 5.

Para verlo a mano: `curl -s localhost:8082/actuator/health` (sección `circuitBreakers`) y `curl -s localhost:8082/actuator/circuitbreakerevents`.

## 5. Escenario 6: evento en SQS y duplicado (en la EC2)

```bash
bash tests/demo/escenario-6-evento-duplicado.sh
```

Reenvía a SQS el último evento: auditoría lo recibe dos veces, guarda **una sola fila** con `vecesRecibido = 2` y deja en el log `evento duplicado ignorado`. Para la evidencia también sirve: consola **SQS → transferencias-eventos → Enviar y recibir mensajes → Sondear** (verás mensajes si auditoría está detenida), y **CloudWatch → Logs Insights** sobre `/nubetransfer/transferencias-service` filtrando por `transferId`.

---

## 6. Capturas para el viernes (rol Backend)

- `docker ps` en la EC2 con los 3 servicios arriba.
- Postman Runner en verde (o la salida del script de escenarios 1-4).
- Saldos antes y después (escenario 1) y el 422 (escenario 2).
- Duplicado: 200 + `Idempotent-Replayed: true` y `/cuentas/1/movimientos` con un solo débito.
- Salida del script del escenario 5 (OPEN → CLOSED).
- CloudWatch Logs: una transferencia seguida por `transferId` (los logs son JSON con `correlationId`, `transferId` y `estado`).
- Swagger: en la EC2, `curl -s localhost:8082/v3/api-docs | head -c 400` (o en local, http://localhost:8082/swagger-ui.html).

---

## 7. Si algo falla

| Síntoma | Causa probable y solución |
|---|---|
| El gateway responde **502** | Los servicios aún arrancan (espera 1 min) o se cayeron: `docker ps -a` y `docker logs cuentas-service --tail 50` |
| `docker logs` dice *"Found non-empty schema(s) ... without schema history table"* | El esquema ya tenía tablas creadas a mano. Avísame antes de borrar nada; se arregla vaciando ese esquema |
| *"password authentication failed"* | `.env.aws` no está o está viejo: vuelve a correr `/opt/nubetransfer/cargar-secretos.sh` y `docker compose ... up -d` |
| Un contenedor no arranca y dice *"failed to initialize logging driver"* | El grupo de logs `/nubetransfer/<servicio>` no existe en CloudWatch o el rol no tiene permiso para escribir en él |
| Eventos no llegan a auditoría | `docker logs transferencias-service | grep -i sqs`. Si dice *"SQS_QUEUE_URL vacio"*, falta el parámetro `/nubetransfer/sqs/queue-url` en SSM |
| El build se queda sin memoria | `docker compose ... build cuentas-service` y luego los otros, de a uno |

Ver logs en vivo: `docker logs -f transferencias-service`.
Reiniciar todo: `docker compose --env-file /opt/nubetransfer/.env.aws -f docker-compose.aws.yml up -d --build`.

---

## 8. Probar en local (opcional, sin gastar créditos)

Con Docker Desktop en tu PC, en la raíz del repo:

```bash
docker compose up -d --build        # gateway en http://localhost:8080
bash tests/demo/escenarios-1-a-4.sh localhost:8080
bash tests/demo/escenario-5-circuit-breaker.sh
```

Si recreas un servicio y el gateway local da 502, reinícialo: `docker restart gateway`.

---

## 9. Cómo explicarlo en la presentación (preguntas probables de Ian)

**¿Qué pasa si el crédito da timeout pero sí se aplicó?**
La transferencia pasa a `EN_VERIFICACION`. Nunca compensamos a ciegas: el job consulta `GET /internal/operaciones/{id}-C` en cuentas-service. Si el crédito se aplicó, la marca `COMPLETADA`; si no, reintenta el crédito (hasta 3 veces) y recién ahí compensa. Lo probamos con una latencia simulada de 3 s: el crédito se aplicó una sola vez aunque hubo 3 reintentos.

**¿Por qué es seguro reintentar?**
Porque cada operación de dinero lleva un `operacionId` único (`{transferId}-D`, `-C`, `-R`) y la tabla `movimiento` tiene `UNIQUE(operacion_id)`. Si llega dos veces, cuentas-service devuelve el resultado original sin mover el dinero de nuevo. La API pública usa lo mismo con `Idempotency-Key` + hash del cuerpo (misma clave con otro cuerpo da 409).

**¿Saga orquestada o coreografiada?**
Orquestada: transferencias-service es el "director" que llama a cuentas paso a paso y guarda cada estado (con historial) en su base. En la coreografiada cada servicio reacciona a eventos de los otros y no hay un lugar central que sepa en qué va la transferencia; la orquestada es más fácil de seguir, recuperar y explicar.

**¿Cuándo se abre el circuito?**
Resilience4j mira las últimas 10 llamadas a cuentas-service (mínimo 5). Si el 50 % o más fallan por timeout, conexión rechazada o error 5xx, se abre por 10 s: las llamadas fallan al instante con 503, sin saturar al servicio caído. Luego pasa a semiabierto, deja pasar 3 llamadas de prueba y, si salen bien, se cierra. Un 422 de negocio (fondos insuficientes) **no** cuenta como falla.

**¿Cómo evitan saldos negativos?**
El débito es una sola sentencia: `UPDATE cuenta SET saldo = saldo - :monto WHERE id = :id AND saldo >= :monto AND estado = 'ACTIVA'`. Si afecta 0 filas, no hay fondos. Además está `CHECK (saldo >= 0)` en la base como última barrera.

**¿Cómo funciona el outbox y SQS?**
El cambio de estado y el evento se guardan en la misma transacción (tabla `outbox_evento`). Un publicador cada 2 s envía los pendientes a SQS con un `eventId`. Si se cae entre enviar y marcar, el evento sale dos veces; auditoría usa `eventId` como clave primaria y descarta el duplicado. Si un mensaje falla 3 veces, SQS lo manda a la DLQ.

---

## 10. Referencia rápida de la API

| Método y ruta | Descripción | Respuestas |
|---|---|---|
| `POST /cuentas` | `{ "titular": "...", "saldoInicial": 20000 }` | 201, 400 |
| `GET /cuentas/{id}` · `/saldo` · `/movimientos` | Datos, saldo, movimientos | 200, 404 |
| `GET /cuentas` | Lista de cuentas (sin las cerradas) | 200 |
| `POST /cuentas/{id}/bloquear` · `/desbloquear` · `/cerrar` | Cambia el estado. Cerrar no borra la fila (queda CERRADA con su historial) y no se puede reabrir | 200, 404, 409 |
| `POST /transferencias` + cabecera `Idempotency-Key` | `{ "origenId": 1, "destinoId": 2, "monto": 10000 }` | 201 completada o compensada, 200 duplicado, 202 en verificación, 400, 404, 409, 422, 503 |
| `GET /transferencias/{id}` · `/historial` | Estado y cambios de la Saga | 200, 404 |
| `GET /transferencias?cuentaId=1` | Transferencias de una cuenta | 200 |
| `GET /auditoria/eventos` (`?transferId=`) | Eventos recibidos desde SQS | 200 |

Internos (solo desde la EC2; Nginx los bloquea): `POST /internal/cuentas/{id}/debitos`, `/creditos`, `POST /internal/operaciones/{opId}/reversa`, `GET /internal/operaciones/{opId}`, `GET /internal/outbox`, `POST /internal/outbox/{eventId}/reenviar`.

Configuración de resiliencia (en `transferencias-service/src/main/resources/application.properties`): timeout conexión 1 s y lectura 2 s; retry 3 intentos (200 ms → 400 ms) solo en timeout/5xx; circuit breaker ventana 10, 50 %, 10 s abierto, 3 llamadas en semiabierto; job de recuperación cada 15 s.
