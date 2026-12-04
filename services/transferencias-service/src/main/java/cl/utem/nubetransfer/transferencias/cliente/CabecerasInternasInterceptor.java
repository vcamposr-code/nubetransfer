package cl.utem.nubetransfer.transferencias.cliente;

import org.slf4j.MDC;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;

/** Propaga X-Correlation-Id (para seguir la peticion en CloudWatch) y agrega X-Internal-Token. */
class CabecerasInternasInterceptor implements ClientHttpRequestInterceptor {
    private final String token;

    CabecerasInternasInterceptor(String token) {
        this.token = token;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution) throws IOException {
        String correlationId = MDC.get("correlationId");
        if (correlationId != null) {
            request.getHeaders().set("X-Correlation-Id", correlationId);
        }
        if (token != null && !token.isEmpty()) {
            request.getHeaders().set("X-Internal-Token", token);
        }
        return execution.execute(request, body);
    }
}
