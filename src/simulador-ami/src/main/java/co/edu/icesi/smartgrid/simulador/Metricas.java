package co.edu.icesi.smartgrid.simulador;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

public final class Metricas {

    private static final class Segundo {
        final LongAdder generados = new LongAdder();
        final LongAdder aceptados = new LongAdder();
        final LongAdder rechazados = new LongAdder();
        final LongAdder perdidos = new LongAdder();
        final LongAdder reintentos = new LongAdder();
        final List<Long> latencias = Collections.synchronizedList(new ArrayList<>());
        volatile int tasaObjetivo;
    }

    private final long inicioMs;
    private final Map<Long, Segundo> serie = new ConcurrentHashMap<>();
    private final List<Long> latencias = Collections.synchronizedList(new ArrayList<>());
    private final LongAdder generados = new LongAdder();
    private final LongAdder aceptados = new LongAdder();
    private final LongAdder rechazados = new LongAdder();
    private final LongAdder perdidos = new LongAdder();
    private final LongAdder reintentos = new LongAdder();
    private final LongAdder criticosGenerados = new LongAdder();
    private final LongAdder criticosAceptados = new LongAdder();
    private final LongAdder criticosPerdidos = new LongAdder();

    public Metricas(long inicioMs) {
        this.inicioMs = inicioMs;
    }

    private Segundo segundo(long ahoraMs) {
        return serie.computeIfAbsent((ahoraMs - inicioMs) / 1000, k -> new Segundo());
    }

    public void generado(long ahoraMs, int cantidad, int criticos, int tasaObjetivo) {
        Segundo s = segundo(ahoraMs);
        s.generados.add(cantidad);
        s.tasaObjetivo = tasaObjetivo;
        generados.add(cantidad);
        criticosGenerados.add(criticos);
    }

    public void confirmado(long ahoraMs, int aceptadosLote, int rechazadosLote, int criticos, long latenciaMs) {
        Segundo s = segundo(ahoraMs);
        s.aceptados.add(aceptadosLote);
        s.rechazados.add(rechazadosLote);
        s.latencias.add(latenciaMs);
        aceptados.add(aceptadosLote);
        rechazados.add(rechazadosLote);
        latencias.add(latenciaMs);
        if (rechazadosLote == 0) {
            criticosAceptados.add(criticos);
        }
    }

    public void perdido(long ahoraMs, int cantidad, int criticos) {
        segundo(ahoraMs).perdidos.add(cantidad);
        perdidos.add(cantidad);
        criticosPerdidos.add(criticos);
    }

    public void reintento(long ahoraMs) {
        segundo(ahoraMs).reintentos.increment();
        reintentos.increment();
    }

    public long generados() {
        return generados.sum();
    }

    public long aceptados() {
        return aceptados.sum();
    }

    public long perdidos() {
        return perdidos.sum();
    }

    public void escribir(Path carpeta, String etiqueta, Map<String, String> parametros, int pendientes) throws IOException {
        Files.createDirectories(carpeta);
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(carpeta.resolve(etiqueta + "_serie.csv"), StandardCharsets.UTF_8))) {
            w.println("segundo,tasa_objetivo,generados,aceptados,rechazados,perdidos,reintentos,latencia_p50_ms,latencia_p95_ms,latencia_p99_ms");
            serie.keySet().stream().sorted().forEach(k -> {
                Segundo s = serie.get(k);
                List<Long> l;
                synchronized (s.latencias) {
                    l = new ArrayList<>(s.latencias);
                }
                w.printf("%d,%d,%d,%d,%d,%d,%d,%s,%s,%s%n", k, s.tasaObjetivo, s.generados.sum(), s.aceptados.sum(),
                        s.rechazados.sum(), s.perdidos.sum(), s.reintentos.sum(), p(l, 50), p(l, 95), p(l, 99));
            });
        }
        List<Long> todas;
        synchronized (latencias) {
            todas = new ArrayList<>(latencias);
        }
        long gen = generados.sum();
        double duracionS = Math.max(1, serie.keySet().stream().mapToLong(Long::longValue).max().orElse(0) + 1);
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(carpeta.resolve(etiqueta + "_resumen.csv"), StandardCharsets.UTF_8))) {
            w.println("metrica,valor");
            parametros.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(e -> w.println("param_" + e.getKey() + "," + e.getValue().replace(',', ' ')));
            w.println("generados," + gen);
            w.println("aceptados," + aceptados.sum());
            w.println("rechazados," + rechazados.sum());
            w.println("perdidos," + perdidos.sum());
            w.println("pendientes_sin_confirmar," + pendientes);
            w.println("reintentos," + reintentos.sum());
            w.println("success_rate_pct," + pct(aceptados.sum(), gen));
            w.println("missing_rate_pct," + pct(gen - aceptados.sum(), gen));
            w.println("criticos_generados," + criticosGenerados.sum());
            w.println("criticos_aceptados," + criticosAceptados.sum());
            w.println("criticos_perdidos," + criticosPerdidos.sum());
            w.println("throughput_promedio_dps," + String.format(java.util.Locale.ROOT, "%.1f", aceptados.sum() / duracionS));
            w.println("latencia_lote_p50_ms," + p(todas, 50));
            w.println("latencia_lote_p95_ms," + p(todas, 95));
            w.println("latencia_lote_p99_ms," + p(todas, 99));
        }
    }

    public String resumenConsola(int pendientes) {
        long gen = generados.sum();
        List<Long> todas;
        synchronized (latencias) {
            todas = new ArrayList<>(latencias);
        }
        return String.format(java.util.Locale.ROOT,
                "generados=%d aceptados=%d perdidos=%d pendientes=%d reintentos=%d success=%s%% missing=%s%% p95=%sms",
                gen, aceptados.sum(), perdidos.sum(), pendientes, reintentos.sum(),
                pct(aceptados.sum(), gen), pct(gen - aceptados.sum(), gen), p(todas, 95));
    }

    private static String pct(long a, long b) {
        return b == 0 ? "0.00" : String.format(java.util.Locale.ROOT, "%.2f", a * 100.0 / b);
    }

    private static String p(List<Long> valores, int percentil) {
        if (valores.isEmpty()) {
            return "";
        }
        List<Long> o = new ArrayList<>(valores);
        Collections.sort(o);
        int i = (int) Math.ceil(percentil / 100.0 * o.size()) - 1;
        return Long.toString(o.get(Math.max(0, Math.min(o.size() - 1, i))));
    }
}
