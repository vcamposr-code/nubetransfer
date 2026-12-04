package cl.utem.nubetransfer.cuentas.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Defensa en profundidad: aunque Nginx ya bloquea /internal/** desde Internet,
 * si INTERNAL_TOKEN esta configurado (en AWS viene de SSM) se exige la cabecera X-Internal-Token.
 */
@Component
@Order(10)
public class InternalTokenFilter extends OncePerRequestFilter {
    private final byte[] token;

    public InternalTokenFilter(@Value("${nubetransfer.internal-token:}") String token) {
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return token.length == 0 || !request.getRequestURI().startsWith("/internal");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String recibido = req.getHeader("X-Internal-Token");
        if (recibido == null || !MessageDigest.isEqual(token, recibido.getBytes(StandardCharsets.UTF_8))) {
            res.setStatus(403);
            res.setContentType("application/json");
            res.getWriter().write("{\"codigo\":\"ACCESO_DENEGADO\",\"mensaje\":\"Token interno invalido\",\"path\":\""
                    + req.getRequestURI().replaceAll("[^A-Za-z0-9/_-]", "") + "\"}");
            return;
        }
        chain.doFilter(req, res);
    }
}
