package co.edu.icesi.smartgrid.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.LongAdder;

public class AuditoriaFilter extends OncePerRequestFilter {

    private static final LongAdder RECHAZADAS = new LongAdder();

    @Override
    protected void doFilterInternal(HttpServletRequest solicitud, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        cadena.doFilter(solicitud, respuesta);
        int estado = respuesta.getStatus();
        if (estado == 401 || estado == 403 || estado == 429) {
            RECHAZADAS.increment();
            System.out.printf("AUDITORIA %s %d %s %s desde %s (rechazadas=%d)%n", LocalDateTime.now(), estado,
                    solicitud.getMethod(), solicitud.getRequestURI(), solicitud.getRemoteAddr(), RECHAZADAS.sum());
        }
    }

    public static long rechazadas() {
        return RECHAZADAS.sum();
    }
}
