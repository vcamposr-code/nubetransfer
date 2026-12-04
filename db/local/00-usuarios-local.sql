-- SOLO PARA DESARROLLO LOCAL (docker-compose.yml). En AWS se usa db/seguridad/usuarios-por-servicio.sql
-- con contrasenas generadas en SSM. Mismo modelo: un usuario por servicio, duenio solo de su esquema.
CREATE ROLE cuentas_app        LOGIN PASSWORD 'local';
CREATE ROLE transferencias_app LOGIN PASSWORD 'local';
CREATE ROLE auditoria_app      LOGIN PASSWORD 'local';

REVOKE ALL ON SCHEMA public FROM PUBLIC;
CREATE SCHEMA cuentas        AUTHORIZATION cuentas_app;
CREATE SCHEMA transferencias AUTHORIZATION transferencias_app;
CREATE SCHEMA auditoria      AUTHORIZATION auditoria_app;

ALTER ROLE cuentas_app        SET search_path = cuentas;
ALTER ROLE transferencias_app SET search_path = transferencias;
ALTER ROLE auditoria_app      SET search_path = auditoria;
