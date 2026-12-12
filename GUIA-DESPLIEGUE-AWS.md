# Guía paso a paso: desplegar la parte de seguridad en tu cuenta AWS

Para: Javier (Cloud Security Engineer), proyecto NubeTransfer, Cloud Banking Lab UTEM.
Cuenta: la tuya, plan gratuito con créditos, región us-east-1 (Norte de Virginia).
Tiempo total: unos 45 minutos (25 son de espera mientras AWS crea la base de datos).

## Dónde se hace todo

Todo se hace desde **AWS CloudShell**, en el navegador. Es el ícono **>_** de la barra superior de la consola, o el botón **CloudShell** abajo a la izquierda. Es una terminal Linux que AWS te presta, con AWS CLI y tu sesión ya configuradas. No instalas nada en tu PC.

La infraestructura está escrita como código en **CloudFormation** (`infra/cloudformation/nubetransfer-infra.yaml`). Es el servicio de AWS que lee la plantilla, crea todo en orden y guarda él mismo el estado, y con un comando lo borra todo. Por eso no usamos Terraform: no hay que instalarlo ni compartir un archivo de estado entre los 4. Cualquiera puede ver el estado en **CloudFormation → Pilas**. En el informe se presenta como "infraestructura como código".

**Tu instancia api-lab3 (Lab 3) y su rol no se tocan.** El stack crea todo en una VPC nueva y separada.

| Paso | Qué | Comando |
|---|---|---|
| 1 | Abrir CloudShell y subir archivos | consola |
| 2 | Proteger root, usuarios del equipo y alerta de gasto | `00-` y `01-` |
| 3 | Secretos | `02-crear-parametros-ssm.sh` |
| 4 | Desplegar la infraestructura | `03-desplegar-stack.sh` |
| 5 | Verificar en consola y sacar capturas | consola |
| 6 | Probar el gateway | `curl` |
| 7 | Usuarios de BD por servicio y `.env` | `04-` y Session Manager |
| 8 | Evidencias automáticas | `05-` y `06-` |
| 9 | Apagar cada noche | `07-apagar-encender.sh` |
| 10 | Borrar todo después del 11 de diciembre | `99-eliminar-todo.sh` |

---

## Paso 1. Abrir CloudShell y subir los archivos

1. Entra a https://console.aws.amazon.com y revisa que la región, arriba a la derecha, sea **Estados Unidos (Norte de Virginia)**.
2. Abre **CloudShell** y espera a que aparezca `[cloudshell-user@ip-... ~]$`.
3. Descarga `seguridad-nubetransfer.zip` de este hilo a tu PC.
4. En CloudShell, ve a **Acciones → Cargar archivo** y elige el zip.
5. Copia y pega:

```bash
unzip -o seguridad-nubetransfer.zip
cd security
chmod +x infra/scripts/*.sh
aws sts get-caller-identity      # debe mostrar tu número de cuenta
```

Los archivos de CloudShell se guardan entre sesiones, así que esto se hace una sola vez. Los otros días basta con abrir CloudShell y escribir `cd security`. Cuando el código esté en el repo de GitHub del grupo, pueden usar `git clone` en vez del zip.

---

## Paso 2. Preparar la cuenta para trabajar los 4 (una sola vez)

### 2.1 Protege tu usuario raíz
Si entras con tu correo, estás usando el usuario **raíz** (root). Puede hacerlo todo, incluso cerrar la cuenta.
1. Arriba a la derecha, abre tu nombre → **Credenciales de seguridad** → **Asignar dispositivo MFA** → *Aplicación de autenticación* (Google Authenticator, Microsoft Authenticator o Authy).
2. Después del paso 2.2, entra siempre con tu usuario IAM `javier` y deja root guardado.

### 2.2 Un usuario IAM por compañero, con MFA y permisos mínimos según su rol

```bash
./infra/scripts/00-crear-usuarios-equipo.sh
```

El script crea 4 grupos, uno por rol de la pauta, y un usuario en cada uno:

| Usuario | Grupo | Puede | No puede |
|---|---|---|---|
| `javier` | nubetransfer-security | Administrar todo (es quien despliega la infraestructura) | Nada sin MFA |
| `ian` | nubetransfer-backend | Entrar a las EC2 del proyecto con Session Manager para desplegar los servicios, leer logs, ver colas y revisar la DLQ, subir evidencias | Crear o borrar recursos, ver secretos, tocar IAM |
| `felipe` | nubetransfer-database | Ver la RDS, crear snapshots, leer logs de BD, entrar con Session Manager, subir respaldos | Borrar o modificar la RDS, ver secretos |
| `vicente` | nubetransfer-pm | Ver toda la consola en modo lectura, ver costos, subir evidencias y el informe al bucket | Cambiar recursos |

Sin MFA, nadie puede hacer nada salvo configurar su MFA. Además, todos quedan limitados a us-east-1. Las políticas están en `infra/iam/equipo/` y sirven como evidencia de privilegio mínimo también para las personas, no solo para la app. Si quieren otros nombres de usuario: `USER_BACKEND=ian.perez ./infra/scripts/00-crear-usuarios-equipo.sh`.

El script imprime **una contraseña temporal por persona**. Entrégala por privado, nunca en el grupo ni en el repo. Luego cada compañero:
1. Entra a la URL que imprime el script (`https://<id-de-cuenta>.signin.aws.amazon.com/console`) con su usuario.
2. Cambia la contraseña.
3. Activa su MFA: su nombre arriba a la derecha → **Credenciales de seguridad** → **Asignar MFA**.
4. Cierra sesión y vuelve a entrar usando el MFA. Desde ahí tiene sus permisos.

> **Por consola, si prefieres hacerlo con clics:**
> 1. **IAM → Políticas → Crear política → JSON**: pega el archivo de `infra/iam/equipo/` con `ACCOUNT_ID` reemplazado por tu número de cuenta (12 dígitos, sin guiones).
> 2. **IAM → Grupos de usuarios → Crear grupo**: adjunta esa política y además `nubetransfer-exigir-mfa-y-region`.
> 3. **IAM → Usuarios → Crear usuario**: marca "Proporcionar acceso a la consola" y "debe crear una nueva contraseña", y agrégalo al grupo.

### 2.3 Alerta de presupuesto
Tienes ~132 USD de crédito. Con todo encendido el proyecto gasta ~4 USD al día. Crea la alerta con tu correo:

```bash
./infra/scripts/01-alerta-presupuesto.sh tu-correo@ejemplo.com 30
```

AWS te avisa cuando el gasto llega al 50 %, 80 % y 100 % de 30 USD, y también si el pronóstico del mes supera ese monto. La alerta mide el gasto real aunque lo paguen los créditos.
*Por consola:* **Facturación y administración de costos → Presupuestos → Crear presupuesto → Presupuesto mensual de costos**.

### 2.4 Cómo se reparten el trabajo

- **Código:** un repo de GitHub compartido (lo crea Vicente) con la estructura del plan. Tus archivos van en `infra/`, `gateway/`, `db/seguridad/`, `.gitignore`, `.env.example`, `.gitleaks.toml` y `.github/workflows/gitleaks.yml`. La rama `main` va protegida y cada tarea entra con un PR.
- **Infraestructura:** solo tú la cambias. Si alguien necesita algo (otro puerto, otra cola), lo pide. Tú editas la plantilla en el repo y vuelves a correr el Paso 4, y AWS aplica solo la diferencia.
- **Servicios:** Ian entra a la EC2 App con Session Manager, hace `git pull` y luego `docker compose up`. Nadie necesita llaves `.pem` ni access keys.
- **Secretos:** viven solo en Parameter Store. No se copian a WhatsApp, al repo ni a Postman.
- **Gasto:** el último que termina en la noche apaga todo (Paso 9).

---

## Paso 3. Crear los secretos en Parameter Store

```bash
./infra/scripts/02-crear-parametros-ssm.sh
```

El script genera contraseñas aleatorias para la BD (la maestra y una por servicio) y un token interno, y los guarda cifrados como `SecureString` en `/nubetransfer/...`. Nadie los ve: ni tú, ni el repo, ni la plantilla.

✅ **Verificar:** en *Systems Manager* → **Parameter Store** deben aparecer 5 parámetros `SecureString`. 📸 Toma la captura **sin** pulsar "Mostrar valor descifrado".

## Paso 4. Desplegar toda la infraestructura

```bash
./infra/scripts/03-desplegar-stack.sh
```

Para ahorrar el NAT Gateway (~1,1 USD al día) existe `CREATE_NAT=false ./infra/scripts/03-desplegar-stack.sh`. Con esa opción, la EC2 App queda en la subred pública pero **sin ninguna regla de entrada desde Internet**, y eso se documenta como decisión de costo. Con tus créditos recomiendo dejar el NAT, porque es el diseño correcto.

El despliegue tarda de 15 a 25 minutos (la RDS es lo más lento). Al final verás `Successfully created/updated stack` y una tabla de **salidas** con la IP del gateway, el endpoint de RDS, la URL de la cola y el bucket. Pásasela al equipo.

Mientras esperas, mira **CloudFormation → Pilas → nubetransfer-infra → Eventos**, donde aparece cada recurso a medida que se crea.

**Qué crea:**
- La VPC 10.0.0.0/26 con 4 subredes /28, Internet Gateway y NAT.
- Las tablas de rutas, donde la de BD no tiene salida a Internet.
- El S3 Gateway Endpoint.
- 3 Security Groups encadenados.
- El bucket S3 privado de evidencias.
- Las colas SQS + DLQ cifradas.
- 4 grupos de CloudWatch Logs con 7 días de retención y 6 consultas guardadas.
- Los roles IAM de privilegio mínimo para cada EC2.
- La RDS PostgreSQL 16 privada y cifrada.
- La EC2 Gateway con Nginx.
- La EC2 App (c7i-flex.large, 4 GB, entra en tu plan gratuito) con Docker y Java 11.

### Si falla (estado ROLLBACK)
En **Eventos**, busca la primera línea `CREATE_FAILED` y lee el motivo:

| Motivo | Solución |
|---|---|
| `Parameter ... /nubetransfer/db/master/password not found` | Falta el Paso 3. |
| `not authorized to perform ...` | Estás con un usuario sin permisos de administrador. Entra con `javier` (grupo security) usando MFA. |
| Tipo de instancia no elegible o no permitido | En `03-desplegar-stack.sh`, agrega `AppInstanceType=t3.small` dentro de `--parameter-overrides`. Ian tendrá que usar `-Xmx256m` por servicio. |
| Quedó en `ROLLBACK_COMPLETE` | `aws cloudformation delete-stack --stack-name nubetransfer-infra`, espera a que desaparezca y repite el Paso 4. |

## Paso 5. Verificar cada parte en la consola y sacar capturas

Estas capturas son tu evidencia. Guárdalas en `evidencias/2026-12-04/seguridad/`.

| # | Dónde | Qué debes ver | 📸 |
|---|---|---|---|
| 1 | **VPC → Sus VPC → nubetransfer-vpc → Mapa de recursos** | 4 subredes, 3 tablas de rutas, IGW, NAT y endpoint de S3 | Sí |
| 2 | **VPC → Tablas de enrutamiento → nubetransfer-rt-bd-aislada → Rutas** | Solo la ruta `local`, porque la BD no tiene salida a Internet | Sí |
| 3 | **EC2 → Grupos de seguridad** | `sg-gateway`: 8443 (HTTPS) desde 0.0.0.0/0; el 80 no se usa. `sg-app`: 8081-8083 **desde sg-gateway** (un id `sg-...`, no una IP). `sg-rds`: 5432 **desde sg-app** | Una por SG |
| 4 | **EC2 → Instancias** | `nubetransfer-gateway` con IP pública y `nubetransfer-app` **sin IP pública**. En *Detalles*: `IMDSv2: Required` y el rol IAM | Sí |
| 5 | **RDS → Bases de datos → nubetransfer-db** | *Conectividad*: `Accesible públicamente: No` y SG `sg-rds`. *Configuración*: cifrado habilitado y backups de 1 día | Sí, 2 pestañas |
| 6 | **S3 → nubetransfer-evidencias-... → Permisos** | Bloqueo de todo el acceso público activado y política `DenegarSinTLS`. En *Propiedades*: versionado y cifrado SSE-S3 | Sí |
| 7 | **SQS → transferencias-eventos** | DLQ con 3 recepciones y cifrado SSE-SQS | Sí |
| 8 | **CloudWatch → Grupos de registros** | 4 grupos `/nubetransfer/...` con retención de 1 semana | Sí |
| 9 | **CloudWatch → Logs Insights → Consultas guardadas** | 6 consultas `nubetransfer/01...06` | Sí |
| 10 | **IAM → Roles → nubetransfer-app-role** | La política `nubetransfer-app-minimo-privilegio` con recursos por ARN | Sí |
| 11 | **IAM → Usuarios** | 4 usuarios, cada uno con MFA y su grupo | Sí |
| 12 | **CloudTrail → Historial de eventos** | `CreateSecurityGroup` y `AuthorizeSecurityGroupIngress` hechos por tu usuario | Sí |

## Paso 6. Probar el gateway desde Internet

En CloudShell, reemplaza la IP por la salida `GatewayPublicIp`:

```bash
bash infra/scripts/10-activar-https.sh                    # HTTPS en el 8443 con Let's Encrypt; cierra el puerto HTTP inicial
GW=1-2-3-4.sslip.io                                       # la IP publica del gateway, escrita con guiones
curl -i https://$GW:8443/health                           # 200 {"status":"UP"...}
curl -i -X POST https://$GW:8443/internal/cuentas/1/debitos   # 403 ACCESO_DENEGADO   📸
curl -i https://$GW:8443/actuator                         # 404, no se expone
```

`/cuentas` y `/transferencias` responderán **502** hasta que Ian levante los servicios. Es normal.

## Paso 7. Usuarios de BD por servicio y `.env` (junto a Felipe)

1. Desde CloudShell, copia los scripts a la EC2 App sin usar SSH:
   ```bash
   ./infra/scripts/04-copiar-scripts-a-app.sh
   ```
2. Entra a la EC2 App: **EC2 → Instancias → nubetransfer-app → Conectar → pestaña Session Manager → Conectar**. Se abre una terminal en el navegador sin llaves y sin el puerto 22 abierto, y eso mismo es un control que puedes mostrar. Si el botón está deshabilitado, espera 5 minutos y recarga.
3. En esa terminal:
   ```bash
   sudo su - ec2-user
   /opt/nubetransfer/crear-usuarios-bd.sh        # cuentas_app, transferencias_app y auditoria_app, cada uno dueño solo de su esquema  📸
   /opt/nubetransfer/cargar-secretos.sh          # genera /opt/nubetransfer/.env.aws (permisos 600) leyendo SSM con el rol
   /opt/nubetransfer/pruebas-iam-desde-ec2.sh    # privilegio mínimo: lo permitido funciona y lo demás da AccessDenied   📸
   ```
   No muestres el contenido de `.env.aws` en la presentación. Ian lo usa con `env_file: /opt/nubetransfer/.env.aws`.
4. Cuando Felipe haya corrido las migraciones, prueba el aislamiento entre esquemas. El resultado esperado es `permission denied`:
   ```bash
   source /opt/nubetransfer/.env.aws
   PGPASSWORD="$TRANSFERENCIAS_DB_PASSWORD" psql "host=$DB_HOST dbname=nubetransfer user=transferencias_app sslmode=require" \
     -f /opt/nubetransfer/prueba-aislamiento.sql     # 📸
   ```

## Paso 8. Paquete de evidencias automático

De vuelta en CloudShell, dentro de `security`:

```bash
./infra/scripts/05-pruebas-seguridad.sh     # crea evidencias/AAAA-MM-DD/seguridad/*.txt (15 archivos)
./infra/scripts/06-subir-evidencias.sh      # los sube al bucket privado
```

Para bajarlos a tu PC, usa **Acciones → Descargar archivo** en CloudShell o bájalos desde S3. Si cambias `gateway/nginx.conf`, aplica el cambio sin SSH con `./infra/scripts/08-actualizar-nginx.sh`, que valida la configuración antes de reiniciar.

## Paso 9. Apagar cuando no se use (todas las noches)

```bash
./infra/scripts/07-apagar-encender.sh apagar
./infra/scripts/07-apagar-encender.sh encender     # en la siguiente sesión
```

Al encender, **la IP pública del gateway cambia**. El script muestra la nueva y hay que actualizar Postman. El NAT Gateway cobra aunque todo esté apagado, así que si no lo usan por varios días conviene redesplegar con `CREATE_NAT=false`. Una vez al día revisa **Facturación → Inicio**, que muestra el gasto del mes y los créditos que quedan.

## Paso 10. Borrar todo después del 11 de diciembre

```bash
./infra/scripts/99-eliminar-todo.sh     # pide escribir ELIMINAR
```

Se borra todo menos dos cosas que se conservan a propósito: el **bucket de evidencias** y un **snapshot final de la RDS**. Cuando ya no los necesiten:

```bash
BUCKET=nubetransfer-evidencias-$(aws sts get-caller-identity --query Account --output text)
aws s3api delete-objects --bucket $BUCKET --delete "$(aws s3api list-object-versions --bucket $BUCKET --query '{Objects: [Versions, DeleteMarkers][][].{Key:Key,VersionId:VersionId}}' --output json)"
aws s3api delete-bucket --bucket $BUCKET
aws rds describe-db-snapshots --query 'DBSnapshots[?starts_with(DBSnapshotIdentifier, `nubetransfer`)].DBSnapshotIdentifier' --output text
# luego: aws rds delete-db-snapshot --db-snapshot-identifier <id>
aws ssm delete-parameters --names $(aws ssm get-parameters-by-path --path /nubetransfer/ --recursive --query 'Parameters[].Name' --output text)
```

Los usuarios del equipo se borran en **IAM → Usuarios**. Al día siguiente, revisa en **Facturación → Facturas** que el gasto diario quedó en cero.

---

## Costos aproximados (us-east-1, todo encendido)

| Recurso | Aprox. por día |
|---|---|
| NAT Gateway | 1,10 USD + tráfico |
| EC2 App c7i-flex.large | 2,04 USD |
| EC2 Gateway t3.micro | 0,25 USD |
| RDS db.t3.micro | 0,45 USD |
| 2 IP públicas | 0,24 USD |
| S3, SQS, SSM, CloudWatch | centavos |
| **Total** | **~4,1 USD/día** (~3,2 sin NAT) |

Si encienden todo solo en las sesiones de trabajo y lo borran el 11 de diciembre, el proyecto debería costar entre 15 y 25 USD de tus créditos.

## Lo que Ian y Felipe necesitan de ti después del Paso 7

- **Los dos:** su usuario IAM (Paso 2.2) y la tabla de salidas del Paso 4.
- **Ian:**
  - En `docker-compose.aws.yml` debe usar `env_file: /opt/nubetransfer/.env.aws` con las variables de `.env.example`.
  - Debe agregar el bloque `logging` de `docs/seguridad/compose-logging-aws.yml` para que los logs lleguen a CloudWatch.
  - Los logs tienen que ser JSON con los campos `correlationId`, `transferId`, `estado` y `level`, porque así funcionan las consultas guardadas.
  - El código no lleva access keys: el AWS SDK toma las credenciales del rol solo.
  - Swagger y actuator no se exponen en el gateway. Para la demo del Circuit Breaker hay dos opciones: agregar la IP del equipo en el bloque `geo` de `gateway/nginx.conf` y abrir `/admin/transferencias/actuator/circuitbreakers`, o correr `curl localhost:8082/actuator/circuitbreakers` dentro de la EC2 App.
- **Felipe:**
  - Necesita el endpoint de RDS.
  - La versión es **PostgreSQL 16**, porque RDS ya no ofrece la 15 para instancias nuevas. En local deben usar `postgres:16`.
  - Los usuarios por servicio ya quedan creados en el Paso 7, y Flyway se conecta con el usuario de cada servicio, no con `nubeadmin`.
