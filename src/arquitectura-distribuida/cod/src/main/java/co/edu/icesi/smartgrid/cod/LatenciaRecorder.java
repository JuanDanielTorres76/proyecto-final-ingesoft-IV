package co.edu.icesi.smartgrid.cod;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class LatenciaRecorder {

    private final List<Long> muestras = Collections.synchronizedList(new ArrayList<>());

    public void registrar(long emitidoEnMs) {
        if (emitidoEnMs > 0) {
            muestras.add(System.currentTimeMillis() - emitidoEnMs);
        }
    }

    public Map<String, Object> resumen() {
        List<Long> copia;
        synchronized (muestras) {
            copia = new ArrayList<>(muestras);
        }
        Collections.sort(copia);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("muestras", copia.size());
        r.put("p50_ms", percentil(copia, 50));
        r.put("p95_ms", percentil(copia, 95));
        r.put("p99_ms", percentil(copia, 99));
        r.put("max_ms", copia.isEmpty() ? 0 : copia.get(copia.size() - 1));
        return r;
    }

    public void reiniciar() {
        muestras.clear();
    }

    private static long percentil(List<Long> o, int p) {
        if (o.isEmpty()) {
            return 0;
        }
        int i = (int) Math.ceil(p / 100.0 * o.size()) - 1;
        return o.get(Math.max(0, Math.min(o.size() - 1, i)));
    }
}
