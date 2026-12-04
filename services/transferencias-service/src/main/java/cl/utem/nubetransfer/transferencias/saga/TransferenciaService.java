package cl.utem.nubetransfer.transferencias.saga;

import cl.utem.nubetransfer.transferencias.cliente.CuentasClient;
import cl.utem.nubetransfer.transferencias.cliente.CuentasNegocioException;
import cl.utem.nubetransfer.transferencias.dominio.Transferencia;
import cl.utem.nubetransfer.transferencias.dominio.TransferenciaRepository;
import cl.utem.nubetransfer.transferencias.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import static net.logstash.logback.argument.StructuredArguments.kv;

/** Punto de entrada de POST /transferencias: idempotencia de la API publica + inicio de la Saga. */
@Service
public class TransferenciaService {
    private static final Logger log = LoggerFactory.getLogger(TransferenciaService.class);

    private final TransferenciaRepository transferencias;
    private final EstadosService estados;
    private final SagaOrquestador saga;
    private final CuentasClient cuentas;

    public TransferenciaService(TransferenciaRepository transferencias, EstadosService estados,
                                SagaOrquestador saga, CuentasClient cuentas) {
        this.transferencias = transferencias;
        this.estados = estados;
        this.saga = saga;
        this.cuentas = cuentas;
    }

    public Resultado iniciar(String idempotencyKey, Long origenId, Long destinoId, BigDecimal monto) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 64) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DATOS_INVALIDOS", "La cabecera Idempotency-Key es obligatoria (maximo 64 caracteres)");
        }
        String hash = hash(origenId, destinoId, monto);

        // 1) Duplicado: misma clave -> se devuelve la transferencia original sin volver a ejecutarla
        Transferencia previa = transferencias.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (previa != null) {
            return duplicado(previa, hash);
        }

        // 2) Validaciones que no requieren guardar nada
        if (origenId.equals(destinoId)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MISMA_CUENTA", "La cuenta de origen y destino no pueden ser la misma");
        }
        validarDestino(destinoId);

        // 3) Se guarda CREADA (el UNIQUE de idempotency_key protege contra dos peticiones simultaneas)
        Transferencia t;
        try {
            t = estados.crear(new Transferencia(idempotencyKey, hash, origenId, destinoId, monto));
        } catch (DataIntegrityViolationException e) {
            return duplicado(transferencias.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> e), hash);
        }

        // 4) Se ejecuta la Saga
        return new Resultado(saga.avanzar(t.getId()), false);
    }

    private void validarDestino(Long destinoId) {
        try {
            if (!cuentas.existeCuenta(destinoId)) {
                throw new ApiException(HttpStatus.NOT_FOUND, "CUENTA_NO_EXISTE", "La cuenta " + destinoId + " no existe");
            }
        } catch (CuentasNegocioException e) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, e.getCodigo(), e.getMessage());
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            // cuentas-service no responde: no se puede validar ahora. Se guarda igual y la Saga
            // (o el job de recuperacion) lo resolvera; si el destino no existe, se compensa.
            log.warn("no se pudo validar la cuenta destino, se continua", kv("destinoId", destinoId), kv("error", SagaOrquestador.causa(e)));
        }
    }

    private Resultado duplicado(Transferencia previa, String hash) {
        if (!previa.getHashSolicitud().equals(hash)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUTILIZADA",
                    "La Idempotency-Key ya se uso con otros datos (transferencia " + previa.getId() + ")");
        }
        log.info("solicitud duplicada, se devuelve la original", kv("transferId", previa.getId()), kv("estado", previa.getEstado()));
        return new Resultado(previa, true);
    }

    static String hash(Long origenId, Long destinoId, BigDecimal monto) {
        String base = origenId + "|" + destinoId + "|" + monto.stripTrailingZeros().toPlainString();
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(base.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static class Resultado {
        public final Transferencia transferencia;
        public final boolean duplicada;

        Resultado(Transferencia transferencia, boolean duplicada) {
            this.transferencia = transferencia;
            this.duplicada = duplicada;
        }
    }
}
