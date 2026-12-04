package cl.utem.nubetransfer.transferencias.cliente;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Cliente HTTP hacia cuentas-service, protegido con Resilience4j:
 *  - Timeout: conexion 1 s, lectura 2 s (RestTemplate).
 *  - Retry: 3 intentos solo en timeout/5xx (seguro: cada operacion lleva operacionId).
 *  - Circuit Breaker "cuentas": si falla el 50% de las ultimas llamadas se abre y responde al instante
 *    con CallNotPermittedException (la API devuelve 503) sin saturar a cuentas-service.
 * Orden de los decoradores: Retry( CircuitBreaker( llamada ) ), cada intento cuenta en el circuito.
 */
@Component
public class CuentasClient {
    static final String CB = "cuentas";

    private final RestTemplate http;
    private final ObjectMapper json;

    public CuentasClient(RestTemplateBuilder builder, ObjectMapper json,
                         @Value("${cuentas.url}") String url,
                         @Value("${cuentas.timeout-conexion-ms}") long conexionMs,
                         @Value("${cuentas.timeout-lectura-ms}") long lecturaMs,
                         @Value("${nubetransfer.internal-token:}") String token) {
        this.json = json;
        this.http = builder.rootUri(url)
                .setConnectTimeout(Duration.ofMillis(conexionMs))
                .setReadTimeout(Duration.ofMillis(lecturaMs))
                .additionalInterceptors(new CabecerasInternasInterceptor(token))
                .build();
    }

    @Retry(name = CB)
    @CircuitBreaker(name = CB)
    public OperacionCuentas debitar(Long cuentaId, String operacionId, UUID transferId, BigDecimal monto) {
        return post("/internal/cuentas/" + cuentaId + "/debitos", cuerpo(operacionId, transferId, monto));
    }

    @Retry(name = CB)
    @CircuitBreaker(name = CB)
    public OperacionCuentas acreditar(Long cuentaId, String operacionId, UUID transferId, BigDecimal monto) {
        return post("/internal/cuentas/" + cuentaId + "/creditos", cuerpo(operacionId, transferId, monto));
    }

    @Retry(name = CB)
    @CircuitBreaker(name = CB)
    public OperacionCuentas revertir(String operacionDebito) {
        return post("/internal/operaciones/" + operacionDebito + "/reversa", null);
    }

    /** ¿Se aplico la operacion? Se usa antes de compensar cuando hubo un timeout ambiguo. */
    @Retry(name = CB)
    @CircuitBreaker(name = CB)
    public OperacionCuentas consultarOperacion(String operacionId) {
        try {
            return http.getForObject("/internal/operaciones/" + operacionId, OperacionCuentas.class);
        } catch (HttpClientErrorException e) {
            throw negocio(e);
        }
    }

    @Retry(name = CB)
    @CircuitBreaker(name = CB)
    public boolean existeCuenta(Long cuentaId) {
        try {
            http.getForObject("/cuentas/" + cuentaId, JsonNode.class);
            return true;
        } catch (HttpClientErrorException.NotFound e) {
            return false;
        } catch (HttpClientErrorException e) {
            throw negocio(e);
        }
    }

    private OperacionCuentas post(String ruta, Object cuerpo) {
        try {
            return http.postForObject(ruta, cuerpo, OperacionCuentas.class);
        } catch (HttpClientErrorException e) {
            throw negocio(e);
        }
    }

    private static Map<String, Object> cuerpo(String operacionId, UUID transferId, BigDecimal monto) {
        Map<String, Object> m = new HashMap<>();
        m.put("operacionId", operacionId);
        m.put("transferenciaId", transferId);
        m.put("monto", monto);
        return m;
    }

    private CuentasNegocioException negocio(HttpClientErrorException e) {
        String codigo = "ERROR_CUENTAS";
        String mensaje = e.getStatusText();
        try {
            JsonNode n = json.readTree(e.getResponseBodyAsString());
            codigo = n.path("codigo").asText(codigo);
            mensaje = n.path("mensaje").asText(mensaje);
        } catch (Exception ignorada) {
            // cuerpo no JSON: se usan los valores por defecto
        }
        return new CuentasNegocioException(e.getRawStatusCode(), codigo, mensaje);
    }
}
