package co.edu.icesi.smartgrid.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

@Service
@Primary
public class ConsultaCalidadCache implements ConsultaCalidadService {

    private record Entrada(CompletableFuture<Object> valor, long venceNs) {

        boolean vigente(long ahoraNs) {
            return ahoraNs < venceNs && !valor.isCompletedExceptionally();
        }
    }

    private final ConsultaCalidadService origen;
    private final long vigenciaNs;
    private final Map<String, Entrada> entradas = new ConcurrentHashMap<>();
    private final LongAdder aciertos = new LongAdder();
    private final LongAdder fallos = new LongAdder();

    public ConsultaCalidadCache(ConsultaCalidadServiceImpl origen,
                                @Value("${smartgrid.cache-calidad-segundos:300}") long segundos) {
        this.origen = origen;
        this.vigenciaNs = segundos * 1_000_000_000L;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> indicesCalidad(String circuitId, int anio) {
        return (Map<String, Object>) obtener("calidad:" + circuitId + ":" + anio, () -> origen.indicesCalidad(circuitId, anio));
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> historialConsumo(String meterId, int anio) {
        return (List<Map<String, Object>>) obtener("consumo:" + meterId + ":" + anio, () -> origen.historialConsumo(meterId, anio));
    }

    public long aciertos() {
        return aciertos.sum();
    }

    public long fallos() {
        return fallos.sum();
    }

    private Object obtener(String clave, Supplier<Object> carga) {
        long ahora = System.nanoTime();
        Entrada existente = entradas.get(clave);
        if (existente != null && existente.vigente(ahora)) {
            aciertos.increment();
            return esperar(existente.valor());
        }
        Entrada nueva = new Entrada(new CompletableFuture<>(), ahora + vigenciaNs);
        Entrada actual = entradas.compute(clave, (k, v) -> v != null && v.vigente(ahora) ? v : nueva);
        if (actual != nueva) {
            aciertos.increment();
            return esperar(actual.valor());
        }
        fallos.increment();
        try {
            Object valor = carga.get();
            nueva.valor().complete(valor);
            return valor;
        } catch (RuntimeException e) {
            nueva.valor().completeExceptionally(e);
            entradas.remove(clave, nueva);
            throw e;
        }
    }

    private static Object esperar(CompletableFuture<Object> valor) {
        try {
            return valor.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException causa) {
                throw causa;
            }
            throw e;
        }
    }
}
