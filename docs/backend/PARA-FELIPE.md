# Felipe (Database Engineer): qué hacer con el backend nuevo

Hola Felipe. El backend ya está en el repo (carpeta `services/`) y **las migraciones Flyway ya están escritas** siguiendo el modelo del plan. No hay que escribirlas de nuevo: tu trabajo es revisarlas, hacerlas tuyas (tú las presentas), verificarlas en RDS y sacar las evidencias de base de datos.

## 1. Dónde están tus archivos

| Archivo | Qué es |
|---|---|
| `services/cuentas-service/src/main/resources/db/migration/V1__crear_esquema.sql` | Tablas `cuenta` y `movimiento`: `CHECK (saldo >= 0)`, `UNIQUE (operacion_id)`, índices |
| `services/cuentas-service/src/main/resources/db/migration/V2__datos_demo.sql` | Las 4 cuentas demo (A 100.000, B 50.000, C 1.000, D BLOQUEADA) |
| `services/transferencias-service/src/main/resources/db/migration/V1__crear_esquema.sql` | `transferencia` (`UNIQUE idempotency_key`, `CHECK origen <> destino`), `transferencia_historial`, `outbox_evento` |
| `services/auditoria-service/src/main/resources/db/migration/V1__crear_esquema.sql` | `evento_procesado` (PK `event_id` = deduplicación) |
| `db/consultas/01..03-*-evidencias.sql` | Consultas de evidencia por esquema: saldos, movimientos, invariante, estados, outbox, duplicados |
| `db/consultas/04-prueba-concurrencia.sh` | 20 débitos simultáneos: nunca queda saldo negativo |
| `db/modelo-er.dbml` | Modelo para pegar en dbdiagram.io y sacar el diagrama ER |
| `db/seguridad/prueba-aislamiento.sql` | Prueba de aislamiento entre esquemas (ya la tenías) |

**Reglas de Flyway (importante):**
- Las migraciones **no tienen** `CREATE SCHEMA` ni `GRANT`; eso ya lo hizo seguridad.
- **Nunca edites un V1 o V2 que ya corrió en RDS**: Flyway guarda una "huella" (checksum) y el servicio no arranca si el archivo cambia. Cualquier cambio va en un archivo nuevo: `V3__descripcion.sql`.
- Si tú ya habías escrito tus propias migraciones, **no las agregues encima**: compáralas con estas y avísale a Javier antes del despliegue. Si quieres cambiar algo, lo hacemos con un V3.
- Si ya habías creado tablas a mano en RDS, avísale a Javier: Flyway necesita los esquemas vacíos la primera vez.

## 2. Después de que Javier despliegue (Session Manager en nubetransfer-app)

```bash
sudo su - ec2-user
cd ~/nubetransfer
source /opt/nubetransfer/.env.aws
```

**a) Ver que Flyway creó las tablas** (captura):
```bash
PGPASSWORD="$CUENTAS_DB_PASSWORD" psql "host=$DB_HOST dbname=nubetransfer user=cuentas_app sslmode=require" -c '\dt cuentas.*' -c 'select version, description, success from cuentas.flyway_schema_history'
```

**b) Prueba de aislamiento** (captura del `permission denied`):
```bash
PGPASSWORD="$TRANSFERENCIAS_DB_PASSWORD" psql "host=$DB_HOST dbname=nubetransfer user=transferencias_app sslmode=require" -f db/seguridad/prueba-aislamiento.sql
```

**c) Consultas de evidencia**, antes y después de la demo (capturas):
```bash
PGPASSWORD="$CUENTAS_DB_PASSWORD"        psql "host=$DB_HOST dbname=nubetransfer user=cuentas_app sslmode=require"        -f db/consultas/01-cuentas-evidencias.sql
PGPASSWORD="$TRANSFERENCIAS_DB_PASSWORD" psql "host=$DB_HOST dbname=nubetransfer user=transferencias_app sslmode=require" -f db/consultas/02-transferencias-evidencias.sql
PGPASSWORD="$AUDITORIA_DB_PASSWORD"      psql "host=$DB_HOST dbname=nubetransfer user=auditoria_app sslmode=require"      -f db/consultas/03-auditoria-evidencias.sql
```
En la 01, la sección **5 (invariante)** debe salir `ok = t` en todas las cuentas, y la **3 (operacion_id repetidos)** debe salir vacía.

**d) Prueba de concurrencia** (captura). Usa una cuenta nueva para no tocar las cuentas de la demo:
```bash
curl -s -X POST localhost:8081/cuentas -H 'Content-Type: application/json' -d '{"titular":"Cliente Demo Concurrencia","saldoInicial":55000}'
# anota el "id" que devuelve, por ejemplo 5
bash db/consultas/04-prueba-concurrencia.sh 5 10000
```
Resultado esperado (probado en local): **5 débitos con 201 y 15 con 422**, saldo final 5.000, nunca negativo.

**e) Respaldo:** RDS → nubetransfer-db → Acciones → Tomar instantánea → `nubetransfer-manual-20261204`. Captura.

## 3. Para la presentación del viernes (2 diapositivas)

1. **Modelo de datos:** diagrama ER (pega `db/modelo-er.dbml` en https://dbdiagram.io → Export PNG). Un esquema y un usuario por servicio, sin claves foráneas entre esquemas.
2. **Consistencia e idempotencia en 3 niveles:**
   - API pública: `UNIQUE (idempotency_key)` + hash del cuerpo → doble clic no crea dos transferencias.
   - Entre servicios: `UNIQUE (operacion_id)` → un reintento no debita dos veces.
   - Mensajería: PK `event_id` → un mensaje SQS repetido no se registra dos veces.
   - Más el débito atómico (`UPDATE ... WHERE saldo >= monto`) y `CHECK (saldo >= 0)` como última barrera.

## 4. Preguntas que te pueden hacer

- **¿Cómo evitan saldos negativos con dos transferencias simultáneas?** El débito es una sola sentencia `UPDATE cuenta SET saldo = saldo - :monto WHERE id = :id AND saldo >= :monto AND estado = 'ACTIVA'`. PostgreSQL bloquea la fila durante el UPDATE, así que la segunda espera y vuelve a evaluar la condición. Si ya no alcanza, afecta 0 filas y se responde 422. La prueba de concurrencia lo demuestra.
- **¿Por qué un esquema por servicio?** Cada microservicio es dueño de sus datos; PostgreSQL lo impone con permisos (la prueba de aislamiento da `permission denied`).
- **¿Qué pasa si llega el mismo evento dos veces?** El INSERT en `evento_procesado` usa `ON CONFLICT DO NOTHING` sobre la PK `event_id`: se ignora y solo se cuenta en `veces_recibido`.
- **¿Cómo restaurarían la BD?** Desde la instantánea manual o el backup automático: RDS → Restaurar instantánea crea una instancia nueva; se apunta el `DB_HOST` de SSM a ella.
