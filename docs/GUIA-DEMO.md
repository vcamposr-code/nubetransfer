# Guía de la demo en vivo

Página: **https://100-56-242-176.sslip.io:8443/** (todo se hace desde la página principal). El gateway solo acepta HTTPS en el puerto 8443, con certificado de Let's Encrypt; los puertos 80 y 443 están cerrados.
Consola AWS: región us-east-1 (N. Virginia).

## Antes de empezar (5 minutos antes)

1. Abrir la página y revisar que los 4 indicadores de arriba (Gateway, Cuentas, Transferencias, Auditoría) estén en verde.
2. Abrir la consola de AWS en otra pestaña.
3. Dejar abierta una terminal en la EC2 App:
   EC2 → Instancias → `nubetransfer-app` → Conectar → pestaña Session Manager → Conectar.
   En esa terminal escribir una vez:
   ```bash
   sudo su - ec2-user
   cd ~/nubetransfer
   ```

## Los 11 casos, paso a paso

Para cada caso: qué hacer, qué se ve y qué herramientas participan.

| # | Caso | Qué hacer en la página | Resultado esperado | Herramientas que participan |
|---|---|---|---|---|
| 1 | Creación de cuenta | En "Cuentas" escribir nombre y saldo inicial → **Crear cuenta** | "Cuenta creada correctamente" y aparece en la lista | Navegador → **Nginx (gateway, EC2 pública)** → **cuentas-service (Spring Boot, EC2 privada)** → **Amazon RDS PostgreSQL** (se guarda en la tabla `cuentas.cuenta`) |
| 2 | Consulta de saldo | Clic en una cuenta de la lista | A la derecha, "Detalle de la cuenta" con el saldo grande | Gateway → cuentas-service → RDS |
| 3 | Transferencia exitosa | En "Transferir" elegir Desde / Hacia, monto → **Transferir** | Verde "Transferencia realizada" y los pasos CREADA → DEBITADA → COMPLETADA. Los saldos de la lista cambian | Gateway → **transferencias-service** (orquestador **Saga**) → cuentas-service (débito y abono) → RDS. Luego evento a **Amazon SQS** → **auditoria-service** (abajo, en "Auditoría") |
| 4 | Fondos insuficientes | Transferir un monto mayor al saldo (ej. 9.999.999) | Rojo "La cuenta de origen no tiene saldo suficiente. No se movió dinero." Saldos iguales | cuentas-service hace el débito en **una sola sentencia SQL** que solo descuenta si hay saldo (`saldo >= monto`) |
| 5 | Datos incorrectos | a) Monto vacío o 0. b) Misma cuenta en Desde y Hacia. c) Crear cuenta sin nombre | Rojo con el motivo (HTTP 400 / 422) y "No se movió dinero". En "Detalle técnico" se ve el código | Validaciones de **Spring (Bean Validation)** y manejador global de errores; respuesta JSON con `codigo`, `mensaje` y `correlationId` |
| 6 | Transferencias simultáneas | En la terminal de Session Manager: `python3 tests/carga/prueba-carga.py http://localhost:8081 http://localhost:8082 20` (para más, cambiar 20 por 100, 500 o 1000) | "20 simultaneas … COMPLETADA: 20", suma de saldos igual a la esperada, carrera por saldo "-> OK" | Muchos hilos a la vez contra transferencias-service; el débito atómico en RDS evita saldos negativos. Recargar la página: aparecen las cuentas "Carga origen/destino" |
| 7 | Transferencia duplicada | Después de una transferencia, apretar **Enviar de nuevo la misma (duplicado)** | Verde "Duplicado detectado: no se cobró de nuevo". El saldo bajó una sola vez | Cabecera **Idempotency-Key**: transferencias-service la guarda con índice único; si llega repetida devuelve la misma transferencia |
| 8 | Falla de un microservicio | En la terminal: `docker stop cuentas-service`. El indicador "Cuentas" se pone rojo. Hacer una transferencia | Ámbar "Servicio no disponible: transferencia en espera" (HTTP 503) en ~1 s, la página no se cae | **Circuit Breaker, Timeout y Retry (Resilience4j)** en transferencias-service; Nginx responde JSON controlado si un servicio no contesta |
| 9 | Transacción incompleta | a) **Bloquear** una cuenta en la lista y transferirle dinero. b) La transferencia del caso 8 queda pendiente (clic en ella: estado CREADA) | a) Ámbar "No se pudo completar: el dinero fue devuelto", pasos DEBITADA → COMPENSANDO → COMPENSADA, saldo del origen intacto | **Saga con compensación**: si el abono falla, se hace una REVERSA del débito. Estados guardados en RDS |
| 10 | Recuperación del servicio | En la terminal: `docker start cuentas-service`. Esperar 30–60 s | Indicador "Cuentas" vuelve a verde; la transferencia del caso 8 pasa sola a COMPLETADA (clic en ella para ver los pasos) | **Job de recuperación** (cada 15 s retoma transferencias pendientes) + Circuit Breaker vuelve a CLOSED |
| 11 | Consistencia de datos | Clic en una cuenta: ver su saldo y la lista de transferencias. Comparar con los movimientos | Cada transferencia está en un estado final (COMPLETADA, RECHAZADA o COMPENSADA) y el saldo coincide con lo enviado y recibido. Desbloquear la cuenta del caso 9 | Transacciones locales en RDS + tabla de movimientos con `operacionId` único (no se aplica dos veces) + Outbox para los eventos |

Después del caso 9, apretar **Desbloquear** en la cuenta bloqueada para dejarla como estaba.

## Comandos rápidos (terminal de Session Manager en la EC2 App)

```bash
# Ver los 3 microservicios
docker ps

# Caso 6: transferencias simultáneas (cambiar 20 por 100, 500, 1000)
python3 tests/carga/prueba-carga.py http://localhost:8081 http://localhost:8082 20

# Caso 8: apagar un microservicio
docker stop cuentas-service

# Caso 10: volver a levantarlo
docker start cuentas-service

# Estado del Circuit Breaker (CLOSED / OPEN / HALF_OPEN)
curl -s localhost:8082/actuator/health | python3 -m json.tool | grep -A3 '"cuentas"'

# Logs en vivo de un servicio (Ctrl+C para salir)
docker logs -f --tail 20 transferencias-service
```

## Componentes de AWS que se muestran en la consola

| Servicio | Dónde se ve | Qué función cumple | Por qué se eligió |
|---|---|---|---|
| VPC y subredes | VPC → Your VPCs / Subnets / Route tables | Red privada 10.0.0.0/26 con 4 subredes /28: pública (gateway), privada app, BD-a y BD-b | Tamaño justo para ~6 IPs; aislar por capas |
| Security Groups | VPC → Security groups | Cadena Internet → gateway → app → RDS; cada uno acepta solo al anterior | Mínima exposición: solo el gateway es público |
| EC2 | EC2 → Instancias | `nubetransfer-gateway` (t3.micro, Nginx) y `nubetransfer-app` (c7i-flex.large, 3 microservicios en Docker) | Simple y barato; tamaño elegido con la prueba de carga |
| EBS | EC2 → Volumes | Disco cifrado de cada EC2 | Almacenamiento del sistema y de Docker |
| RDS | RDS → Databases | PostgreSQL 16, privada, cifrada, un esquema por microservicio | Base administrada con respaldos; consistencia transaccional |
| SQS | SQS → Queues | Cola de eventos + DLQ | Desacoplar auditoría; no perder eventos |
| CloudWatch | CloudWatch → Log groups / Logs Insights | Logs JSON de todos los servicios con `correlationId` | Trazar una transferencia de punta a punta |
| S3 | S3 → bucket de evidencias | Evidencias privadas y cifradas | Almacenamiento barato y durable |
| IAM | IAM → Roles / Users | Un rol por EC2 con permisos mínimos; usuarios con MFA | Privilegio mínimo, sin claves en las máquinas |
| Systems Manager | Parameter Store / Session Manager | Secretos cifrados; acceso a las EC2 sin SSH | Sin contraseñas en el código ni puertos 22 abiertos |
| CloudFormation | CloudFormation → Stacks | Toda la infraestructura en un template | Despliegue reproducible |

No usados (decisión de diseño): ELB/Auto Scaling (Nginx es la entrada única y una instancia soporta la carga medida), EFS (no hay archivos compartidos), Lambda, CloudFront, Route 53 y ACM (no hay dominio propio).
