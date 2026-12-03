-- NubeTransfer - Usuarios de BD por servicio (Cloud Security + Database Engineer)
-- Objetivo: que la regla "persistencia separada" la imponga PostgreSQL, no solo la buena voluntad.
-- Cada servicio tiene su usuario, es duenio SOLO de su esquema y no puede leer los esquemas ajenos.
-- Ejecutar con infra/scripts/crear-usuarios-bd.sh (en la EC2 App) (pasa las contrasenas desde SSM como variables psql).

\set ON_ERROR_STOP on

-- 1) Nadie (PUBLIC) puede conectarse ni crear objetos en el esquema public
REVOKE CONNECT ON DATABASE nubetransfer FROM PUBLIC;
REVOKE ALL ON SCHEMA public FROM PUBLIC;

-- 2) Un usuario de login por servicio (sin superusuario, sin crear BD ni roles)
SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE CONNECTION LIMIT 20 PASSWORD %L', 'cuentas_app', :'cuentas_pwd')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'cuentas_app') \gexec
SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE CONNECTION LIMIT 20 PASSWORD %L', 'transferencias_app', :'transferencias_pwd')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'transferencias_app') \gexec
SELECT format('CREATE ROLE %I LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE CONNECTION LIMIT 20 PASSWORD %L', 'auditoria_app', :'auditoria_pwd')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'auditoria_app') \gexec

-- Si ya existian, se sincroniza la contrasena con la de SSM (permite rotarla)
ALTER ROLE cuentas_app        PASSWORD :'cuentas_pwd';
ALTER ROLE transferencias_app PASSWORD :'transferencias_pwd';
ALTER ROLE auditoria_app      PASSWORD :'auditoria_pwd';

-- En RDS el usuario maestro debe ser miembro del rol para asignarle esquemas
GRANT cuentas_app, transferencias_app, auditoria_app TO nubeadmin;

GRANT CONNECT ON DATABASE nubetransfer TO cuentas_app, transferencias_app, auditoria_app;

-- 3) Un esquema por servicio, cuyo duenio es el usuario del servicio (Flyway crea ahi sus tablas)
CREATE SCHEMA IF NOT EXISTS cuentas        AUTHORIZATION cuentas_app;
CREATE SCHEMA IF NOT EXISTS transferencias AUTHORIZATION transferencias_app;
CREATE SCHEMA IF NOT EXISTS auditoria      AUTHORIZATION auditoria_app;

REVOKE ALL ON SCHEMA cuentas, transferencias, auditoria FROM PUBLIC;

-- 4) Cada usuario solo ve su esquema por defecto
ALTER ROLE cuentas_app        SET search_path = cuentas;
ALTER ROLE transferencias_app SET search_path = transferencias;
ALTER ROLE auditoria_app      SET search_path = auditoria;

-- 5) Verificacion (evidencia para el informe): quien puede usar cada esquema
SELECT n.nspname AS esquema,
       pg_get_userbyid(n.nspowner) AS duenio,
       has_schema_privilege('cuentas_app',        n.nspname, 'USAGE') AS cuentas_app,
       has_schema_privilege('transferencias_app', n.nspname, 'USAGE') AS transferencias_app,
       has_schema_privilege('auditoria_app',      n.nspname, 'USAGE') AS auditoria_app
FROM pg_namespace n
WHERE n.nspname IN ('cuentas', 'transferencias', 'auditoria')
ORDER BY 1;
