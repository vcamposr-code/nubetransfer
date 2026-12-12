# Trabajos realizados por integrante: NubeTransfer

**Equipo Dijkstra** · Laboratorio de Banca en la Nube · UTEM
**Profesor:** Ignacio Briones Santander · **Entrega final:** 11 de diciembre de 2026

Este documento muestra qué hizo cada integrante después del feedback del 4 de diciembre y cómo quedó el proyecto al cierre. Se basa en el plan de mejoras del 8 de diciembre, que repartió las tareas, y en el resumen final del 11 de diciembre, que registra los resultados.

## Resumen

| Integrante | Rol | Aporte principal |
|---|---|---|
| Vicente Campos | Project Manager | Coordinación, plantilla y presentación final, informe técnico en PDF, revisión del presupuesto y control de entregables |
| Ian Tseng | Backend Developer | Pruebas en Postman, demo en vivo, README del repositorio y frontend web |
| Felipe Poblete | Database Engineer | Verificación de la base de datos, snapshot de RDS, presupuesto por servicio y modelo de datos |
| Javier Guerra | Cloud Security Engineer | Red mínima (VPC /26), redespliegue en AWS, diagrama de arquitectura, NAT, pruebas de seguridad y publicación del frontend |

## Vicente Campos (Project Manager)

- Hizo el plan de trabajo y repartió las tareas según los 7 puntos del feedback del profesor.
- Hizo una plantilla única para todo el grupo: una idea por lámina, mismos colores y letra grande, sin títulos ni nombres que se monten.
- Armó la presentación final en `docs/PRESENTACION-NubeTransfer.pptx`. Sigue la secuencia de la pauta y cada integrante expone su especialidad.
- Juntó el informe técnico en `docs/INFORME-TECNICO.pdf`. Incluye todas las secciones de la pauta, más CIDR, NAT, pruebas en Postman y presupuesto.
- Revisó el presupuesto de Felipe.
- Organizó el ensayo con preguntas cruzadas sobre NAT, CIDR y costo total.
- Controló los entregables:
  - repositorio sin secretos (gitleaks)
  - README probado
  - evidencias guardadas

## Ian Tseng (Backend Developer)

- **Pruebas en Postman.** Rehízo la colección de `tests/postman/`: 39 requests en 5 carpetas, con pruebas automáticas y environments Local y AWS. En el despliegue final pasaron **84 de 84** pruebas. Los casos son:

  | Caso | Respuesta |
  |---|---|
  | Transferencia exitosa | 201 |
  | Sin fondos | 422 |
  | Misma cuenta de origen y destino | 422 |
  | Monto inválido | 400 |
  | Cuenta inexistente | 404 |
  | Cuenta destino bloqueada | COMPENSADA |
  | Duplicado con la misma clave | 200, un solo cobro |
  | Misma clave con otro monto | 409 |
  | Acceso a `/internal` desde fuera | 403 |
  | Circuit breaker | 503 |

- **Demo en vivo.** Preparó la demo con casos exitosos, fallidos y recuperados, y un video de respaldo por si fallaba AWS.
- **README.** Escribió el `README.md` de la raíz del repositorio, que la pauta exige. Explica los requisitos, cómo levantar el proyecto en local con Docker Compose, cómo desplegarlo en AWS y cómo correr las pruebas.
- **Frontend.** Hizo el frontend web (`frontend/index.html`), que permite mostrar todos los casos sin Postman. Tiene cuatro secciones:
  - saldos de las cuentas
  - formulario de transferencia con botones de casos rápidos
  - línea de tiempo de la Saga
  - eventos de auditoría
- **Informe.** Entregó la sección de endpoints, Saga y pruebas.

## Felipe Poblete (Database Engineer)

- **Base de datos en el stack redesplegado.** Revisó los esquemas, los usuarios por servicio y la consulta que comprueba que los saldos cuadran.
- **Snapshot.** Sacó el snapshot manual de la RDS nueva.
- **Presupuesto.** Armó la tabla de costo por servicio y explicó para qué sirve cada uno. Con todo encendido cuesta unos 4,1 USD al día, y el costo real del proyecto fue de 15 a 25 USD en créditos.
- **Diagrama de BD.** Rehízo las láminas del modelo de datos y de evidencias de la base de datos con el diagrama en grande.
- **Informe.** Entregó la sección de modelo de datos e idempotencia.

## Javier Guerra (Cloud Security Engineer)

- **Red más chica.** Pasó la VPC de 10.0.0.0/16 a **10.0.0.0/26**, con 4 subredes /28, que es el tamaño mínimo que permite AWS. Para eso borró el stack y lo volvió a desplegar con CloudFormation. Las subredes quedaron así:

  | Subred | CIDR | Contiene |
  |---|---|---|
  | Pública | 10.0.0.0/28 | EC2 Gateway y NAT Gateway |
  | Privada app | 10.0.0.16/28 | EC2 App |
  | Privada BD A | 10.0.0.32/28 | RDS |
  | Privada BD B | 10.0.0.48/28 | Requisito de RDS (2 zonas) |

- **Justificación del CIDR y explicación del NAT.** Las escribió para el informe y la presentación.
- **Diagrama de arquitectura.** Hizo el diagrama nuevo (`docs/diagramas/arquitectura-aws.png`). Muestra la red /26, las subredes, los Security Groups y los servicios administrados.
- **Pruebas de seguridad.** Pasaron **15 de 15** controles:
  - puertos internos cerrados
  - base de datos inaccesible desde Internet
  - `/internal` bloqueado
  - permisos mínimos del rol de la EC2
  - sin claves en las máquinas
  - S3 privado y cifrado
- **Frontend publicado.** Lo sirvió desde el Nginx del gateway, en `/`.
- **Documentación.** Actualizó los documentos de red y seguridad y las preguntas de defensa sobre CIDR y NAT.
- **Costos reales.** Entregó al equipo el gasto real registrado en Billing, porque es la única cuenta con acceso a costos.
- **Cierre.** Le corresponde borrar el stack después de la presentación.

## Trabajo conjunto del equipo

- **Prueba de carga** (`tests/carga/`):
  - Hasta 2000 transferencias simultáneas, más un 10 % de duplicadas, sin errores y con el dinero cuadrado.
  - Con 2000 transferencias a la vez la EC2 App usó 1,7 de 4 GB de memoria.
  - Carrera por el saldo: una cuenta con 50 recibió 2000 transferencias de 1 al mismo tiempo. Pasaron exactamente 50 y el saldo nunca quedó negativo.
- **Repositorio único** con README reproducible y sin secretos (gitleaks en cada push).
- **EC2 App** bajada de 8 GB a 4 GB, con límite de memoria por contenedor.
- **Ensayo de la presentación**: cada integrante preparó la explicación de NAT, CIDR y costo total.

*Todos los montos y usuarios del sistema son ficticios.*
