# Defensa: preguntas probables para el Cloud Security Engineer

Respuestas cortas para practicar en voz alta. Cada una dice qué responder y qué mostrar.

**1. ¿Por qué la RDS no tiene IP pública?**
Porque nadie desde Internet necesita hablar con la base de datos: solo los microservicios. Tiene `PubliclyAccessible = false`, vive en subredes sin ninguna ruta a Internet y su Security Group solo acepta el puerto 5432 desde `sg-app`. *Mostrar:* la consola de RDS con "Accesible públicamente: No" y la evidencia `07-puertos-cerrados.txt`, donde la conexión desde Internet da timeout y el DNS resuelve a 10.0.x.x.

**2. ¿Cómo obtiene credenciales la aplicación sin access keys?**
Con un rol IAM asociado a la EC2 mediante un *instance profile*. El AWS SDK pide credenciales temporales al servicio de metadatos de la instancia (IMDSv2) y AWS las rota solo, cada pocas horas. Si alguien roba la imagen Docker o el repositorio, no encuentra ninguna llave. *Mostrar:* `aws sts get-caller-identity` dentro de la EC2 devuelve `assumed-role/nubetransfer-app-role/...`.

**3. ¿Qué permite exactamente el rol?**
Enviar y consumir mensajes de una sola cola, leer parámetros bajo `/nubetransfer/`, descifrarlos solo a través de SSM, escribir logs en `/nubetransfer/*` y subir archivos solo al prefijo `evidencias/` del bucket. Nada más. *Mostrar:* la salida de `pruebas-iam-desde-ec2.sh`, donde lo permitido sale OK y borrar la cola, listar buckets o crear usuarios sale AccessDenied.

**4. ¿Qué pasa si alguien sube una contraseña al repositorio?**
Hay tres barreras. La primera: `.gitignore` excluye `.env` y `*.pem`. La segunda: gitleaks corre en cada push y PR y marca el commit. La tercera: las contraseñas reales nunca están en archivos del repo, porque viven en Parameter Store. Si igual pasara, se rota el parámetro en SSM, se sincroniza en PostgreSQL con `crear-usuarios-bd.sh`, se regenera el `.env.aws` y se reinician los contenedores. Borrar el commit no basta, porque el secreto ya quedó expuesto en el historial.

**5. ¿Por qué Security Groups que referencian otro SG y no IPs?**
Porque la regla queda "solo instancias del grupo gateway pueden hablar con la app". Si la IP cambia (y cambia al reiniciar), la regla sigue siendo correcta, y no hay forma de colarse usando otra IP de la VPC.

**6. ¿Qué diferencia hay entre Security Group y NACL?**
El Security Group actúa a nivel de instancia, solo tiene reglas de permitir y es *stateful*: si entra una conexión, su respuesta sale sola. La NACL actúa a nivel de subred, admite reglas de permitir y de denegar y es *stateless*, así que hay que abrir también el tráfico de vuelta. Usamos SG porque bastan y son más fáciles de razonar. Las NACL quedan por defecto.

**7. ¿Cómo entran ustedes a las máquinas si no hay puerto 22?**
Con Session Manager de Systems Manager. El agente de la EC2 abre una conexión saliente hacia AWS, y desde la consola o CLI se abre una terminal sobre ella. No hay puertos de entrada ni llaves que repartir, se controla con IAM (cada integrante solo entra a instancias con la etiqueta del proyecto) y cada sesión queda en CloudTrail.

**8. ¿Para qué sirve el NAT Gateway, si la app está en una subred privada?**
Para que la app pueda *salir* a los servicios de AWS (SQS, SSM, CloudWatch) y descargar imágenes, sin que nadie pueda *entrar* desde Internet. El NAT solo traduce conexiones iniciadas desde adentro.

**9. ¿Cómo evitan que alguien llame directo a `/internal/cuentas/{id}/debitos` y se robe plata?**
Con dos capas. Primero, Nginx devuelve 403 a cualquier ruta `/internal`, también con mayúsculas o con trucos como `/cuentas/../internal`. Segundo, los puertos de los servicios solo aceptan conexiones desde `sg-gateway`, así que no se puede saltar el gateway. El orquestador llama a esos endpoints dentro de la red interna de Docker. *Mostrar:* `curl -X POST http://<gw>/internal/cuentas/1/debitos` devuelve 403 y el log del intento aparece en la consulta 03 de Logs Insights.

**10. ¿Cómo se cumple la "persistencia separada" desde seguridad?**
Cada servicio se conecta con su propio usuario de PostgreSQL, que es dueño solo de su esquema. Si transferencias-service intentara leer o modificar la tabla de cuentas, PostgreSQL responde `permission denied for schema cuentas`. La regla no depende de la buena voluntad del programador. *Mostrar:* `prueba-aislamiento.sql`.

**11. ¿Dónde están las contraseñas de la base de datos? ¿Tú las conoces?**
En Parameter Store como SecureString cifrado con KMS. Las generó un script al azar y nadie las ha visto. CloudFormation le pasa la maestra a RDS con una referencia dinámica (`{{resolve:ssm-secure:...}}`), y la app las recibe al arrancar a través del rol. *Mostrar:* Parameter Store con los 5 parámetros, sin descifrar.

**12. ¿Cómo siguen una transferencia en los logs?**
Nginx genera o propaga el `X-Correlation-Id`, y los servicios lo escriben en cada línea JSON junto con el `transferId` y el `estado`. En CloudWatch Logs Insights, la consulta guardada "01-saga-por-transferId" muestra la Saga completa en orden, a través de los tres servicios.

**13. ¿Qué es IMDSv2 y por qué lo activaron?**
Es la versión del servicio de metadatos de la EC2 que exige pedir primero un token con un `PUT`. Protege contra ataques SSRF, en los que una aplicación vulnerable es engañada para hacer un `GET` a `169.254.169.254` y filtrar las credenciales del rol. Lo dejamos en *required*, con límite de 2 saltos para que los contenedores Docker puedan usarlo.

**14. ¿Por qué el bucket niega conexiones sin TLS si ya es privado?**
Por defensa en profundidad: privado controla *quién* accede y la política TLS controla *cómo*. Aunque alguien tenga permisos, sus datos no pueden viajar sin cifrar.

**15. ¿Qué harían distinto en producción?**
HTTPS con certificado de ACM en un ALB, autenticación de usuarios con Cognito o JWT, WAF, Multi-AZ, Secrets Manager con rotación automática y TLS también entre servicios. Lo dejamos fuera porque la pauta valora la solución simple y verificable y no exige alta disponibilidad.

**16. ¿Cómo trabajaron 4 personas en una cuenta sin compartir la clave?**
Cada uno tiene su usuario IAM con MFA obligatorio y un grupo con permisos según su rol: Ian puede desplegar por Session Manager pero no crear recursos, y Vicente solo lee y ve costos. El usuario raíz no se usa, y CloudTrail registra quién hizo cada cambio.

**17. ¿Por qué CloudFormation?**
La infraestructura queda como código en el repositorio, se revisa en PR, se reproduce con un comando y se borra completa para no gastar créditos. AWS guarda el estado, así que el equipo no tiene que compartir un archivo de estado como con Terraform.
