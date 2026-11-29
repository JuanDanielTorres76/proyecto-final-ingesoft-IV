package co.edu.icesi.smartgrid.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RateLimitFilter extends OncePerRequestFilter {

    private static final class Cubeta {
        double fichas;
        long ultimaRecargaNs = System.nanoTime();

        Cubeta(double capacidad) {
            this.fichas = capacidad;
        }
    }

    private final int capacidad;
    private final Map<String, Cubeta> cubetas = new ConcurrentHashMap<>();

    public RateLimitFilter(int solicitudesPorSegundo) {
        this.capacidad = solicitudesPorSegundo;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest solicitud, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String cliente = auth instanceof JwtAuthenticationToken jwt && jwt.getToken().getClaimAsString("azp") != null
                ? jwt.getToken().getClaimAsString("azp") : (auth != null ? auth.getName() : solicitud.getRemoteAddr());
        if (!tomarFicha(cliente)) {
            respuesta.setStatus(429);
            respuesta.setContentType("application/json");
            respuesta.getWriter().write("{\"error\":\"límite de tasa excedido\",\"cliente\":\"" + cliente + "\"}");
            return;
        }
        cadena.doFilter(solicitud, respuesta);
    }

    private boolean tomarFicha(String cliente) {
        Cubeta c = cubetas.computeIfAbsent(cliente, k -> new Cubeta(capacidad));
        synchronized (c) {
            long ahora = System.nanoTime();
            c.fichas = Math.min(capacidad, c.fichas + (ahora - c.ultimaRecargaNs) / 1e9 * capacidad);
            c.ultimaRecargaNs = ahora;
            if (c.fichas >= 1) {
                c.fichas -= 1;
                return true;
            }
            return false;
        }
    }
}
