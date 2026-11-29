package co.edu.icesi.smartgrid.monolito;

import co.edu.icesi.smartgrid.comun.AnalisisTransformador;
import co.edu.icesi.smartgrid.comun.CargadorHistorico;
import co.edu.icesi.smartgrid.comun.Json;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class AnalisisAnualMonolitico {

    private record Trafo(String id, String circuitId, String macromedidorId) {
    }

    private static final String GUARDAR = "INSERT INTO perdidas_mensuales (anio, transformer_id, circuit_id, mes, energia_macro_kwh, "
            + "energia_medidores_kwh, perdida_kwh, perdida_pct, critico, calculado_por) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'monolito') "
            + "ON CONFLICT (anio, transformer_id, mes) DO UPDATE SET energia_macro_kwh = EXCLUDED.energia_macro_kwh, "
            + "energia_medidores_kwh = EXCLUDED.energia_medidores_kwh, perdida_kwh = EXCLUDED.perdida_kwh, "
            + "perdida_pct = EXCLUDED.perdida_pct, critico = EXCLUDED.critico, calculado_por = EXCLUDED.calculado_por";

    private static final String GUARDAR_SOSPECHOSO = "INSERT INTO sospechosos (anio, meter_id, transformer_id, circuit_id, puntaje, caida_pct, "
            + "fecha_cambio, eventos_tamper, sospechoso, calculado_por) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'monolito') "
            + "ON CONFLICT (anio, meter_id) DO UPDATE SET puntaje = EXCLUDED.puntaje, caida_pct = EXCLUDED.caida_pct, "
            + "fecha_cambio = EXCLUDED.fecha_cambio, eventos_tamper = EXCLUDED.eventos_tamper, sospechoso = EXCLUDED.sospechoso, "
            + "calculado_por = EXCLUDED.calculado_por";

    private AnalisisAnualMonolitico() {
    }

    public static void ejecutar(BaseDatos bd, int anio, double umbral, Path salida) throws SQLException, IOException {
        long inicio = System.nanoTime();
        long cpuInicio = cpuProcesoNs();
        List<Trafo> trafos = new ArrayList<>();
        Connection c = bd.tomar();
        int criticos = 0;
        int filas = 0;
        long lecturas = 0;
        int sospechosos = 0;
        try {
            try (Statement s = c.createStatement();
                 ResultSet r = s.executeQuery("SELECT transformer_id, circuit_id, macromedidor_id FROM transformadores ORDER BY transformer_id")) {
                while (r.next()) {
                    trafos.add(new Trafo(r.getString(1), r.getString(2), r.getString(3)));
                }
            }
            c.setAutoCommit(false);
            try (PreparedStatement g = c.prepareStatement(GUARDAR); PreparedStatement gs = c.prepareStatement(GUARDAR_SOSPECHOSO)) {
                for (Trafo t : trafos) {
                    AnalisisTransformador.Resultado res = AnalisisTransformador.analizar(c, t.id(), t.macromedidorId(), anio);
                    lecturas += res.lecturas();
                    for (AnalisisTransformador.Balance b : res.balances()) {
                        double perdida = b.energiaMacroKwh() - b.energiaMedidoresKwh();
                        double pct = b.energiaMacroKwh() > 0 ? perdida / b.energiaMacroKwh() * 100 : 0;
                        boolean critico = pct > umbral;
                        criticos += critico ? 1 : 0;
                        g.setInt(1, anio);
                        g.setString(2, t.id());
                        g.setString(3, t.circuitId());
                        g.setInt(4, b.mes());
                        g.setDouble(5, b.energiaMacroKwh());
                        g.setDouble(6, b.energiaMedidoresKwh());
                        g.setDouble(7, perdida);
                        g.setDouble(8, pct);
                        g.setBoolean(9, critico);
                        g.addBatch();
                        filas++;
                    }
                    for (AnalisisTransformador.Sospechoso sp : res.ranking()) {
                        sospechosos += sp.sospechoso() ? 1 : 0;
                        gs.setInt(1, anio);
                        gs.setString(2, sp.meterId());
                        gs.setString(3, t.id());
                        gs.setString(4, t.circuitId());
                        gs.setDouble(5, sp.puntaje());
                        gs.setDouble(6, sp.caidaPct());
                        gs.setObject(7, sp.fechaCambio());
                        gs.setInt(8, sp.eventosTamper());
                        gs.setBoolean(9, sp.sospechoso());
                        gs.addBatch();
                    }
                }
                g.executeBatch();
                gs.executeBatch();
            }
            c.commit();
            c.setAutoCommit(true);
        } finally {
            bd.devolver(c);
        }
        long duracionMs = (System.nanoTime() - inicio) / 1_000_000;
        long cpuMs = (cpuProcesoNs() - cpuInicio) / 1_000_000;
        long memoriaMb = memoriaPicoMb();
        System.out.printf(Locale.ROOT, "Análisis anual %d (monolito, 1 hilo): %d transformadores, %,d lecturas, %d meses-trafo críticos, %d medidores sospechosos, %d ms, CPU %d ms, memoria pico %d MB%n",
                anio, trafos.size(), lecturas, criticos, sospechosos, duracionMs, cpuMs, memoriaMb);
        Files.createDirectories(salida);
        Path archivo = salida.resolve("analisis_monolito_" + anio + "_" + System.currentTimeMillis() + ".csv");
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(archivo, StandardCharsets.UTF_8))) {
            w.println("implementacion,anio,workers,transformadores,lecturas,meses_trafo,criticos,sospechosos,duracion_ms,cpu_ms,memoria_pico_mb");
            w.printf(Locale.ROOT, "monolito,%d,1,%d,%d,%d,%d,%d,%d,%d,%d%n", anio, trafos.size(), lecturas, filas, criticos, sospechosos, duracionMs, cpuMs, memoriaMb);
        }
        System.out.println("Resultado guardado en " + archivo);
    }

    private static long cpuProcesoNs() {
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
            return os.getProcessCpuTime();
        }
        return 0;
    }

    private static long memoriaPicoMb() {
        long total = 0;
        for (MemoryPoolMXBean p : ManagementFactory.getMemoryPoolMXBeans()) {
            if (p.getType() == java.lang.management.MemoryType.HEAP) {
                total += p.getPeakUsage().getUsed();
            }
        }
        return total / (1024 * 1024);
    }
}
