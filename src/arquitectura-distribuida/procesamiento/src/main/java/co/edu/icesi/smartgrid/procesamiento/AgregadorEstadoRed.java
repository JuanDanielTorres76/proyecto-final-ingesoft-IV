package co.edu.icesi.smartgrid.procesamiento;

import co.edu.icesi.smartgrid.comun.PoolConexiones;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class AgregadorEstadoRed {

    private static final long EXPIRA_ADVERTENCIA_MS = 300_000;
    private static final long EXPIRA_FRAUDE_MS = 1_800_000;

    private static final class Trafo {
        final String circuitId;
        final String macromedidorId;
        int medidores;
        String estado = "normal";
        long actualizadoEnMs;
        final Set<String> enCorte = new HashSet<>();

        Trafo(String circuitId, String macromedidorId) {
            this.circuitId = circuitId;
            this.macromedidorId = macromedidorId;
        }
    }

    private final Map<String, Trafo> trafos = new HashMap<>();

    public AgregadorEstadoRed(PoolConexiones bd) throws SQLException {
        Connection c = bd.tomar();
        try (Statement s = c.createStatement()) {
            try (ResultSet r = s.executeQuery("SELECT transformer_id, circuit_id, macromedidor_id FROM transformadores")) {
                while (r.next()) {
                    trafos.put(r.getString(1), new Trafo(r.getString(2), r.getString(3)));
                }
            }
            try (ResultSet r = s.executeQuery("SELECT transformer_id, count(*) FROM medidores GROUP BY transformer_id")) {
                while (r.next()) {
                    Trafo t = trafos.get(r.getString(1));
                    if (t != null) {
                        t.medidores = r.getInt(2);
                    }
                }
            }
        } finally {
            bd.devolver(c);
        }
    }

    public synchronized Optional<CambioEstado> aplicar(Lectura l, ClasificadorEventos.Clasificacion cl) {
        Trafo t = trafos.get(l.transformerId());
        if (t == null) {
            return Optional.empty();
        }
        long ahora = System.currentTimeMillis();
        String anterior = t.estado;
        switch (cl.estadoRed()) {
            case "corte" -> {
                t.enCorte.add(l.meterId());
                if (l.meterId().equals(t.macromedidorId) || t.enCorte.size() >= Math.max(1, (int) Math.ceil(t.medidores * 0.3))) {
                    t.estado = "corte";
                }
            }
            case "fraude" -> {
                if (!"corte".equals(t.estado)) {
                    t.estado = "fraude";
                }
            }
            case "advertencia" -> {
                if ("normal".equals(t.estado) && l.meterId().equals(t.macromedidorId)) {
                    t.estado = "advertencia";
                }
            }
            default -> {
                t.enCorte.remove(l.meterId());
                if ("corte".equals(t.estado) && t.enCorte.isEmpty()) {
                    t.estado = "normal";
                }
                if ("advertencia".equals(t.estado) && ahora - t.actualizadoEnMs > EXPIRA_ADVERTENCIA_MS) {
                    t.estado = "normal";
                }
                if ("fraude".equals(t.estado) && ahora - t.actualizadoEnMs > EXPIRA_FRAUDE_MS) {
                    t.estado = "normal";
                }
            }
        }
        if (t.estado.equals(anterior)) {
            return Optional.empty();
        }
        t.actualizadoEnMs = ahora;
        return Optional.of(new CambioEstado(l.transformerId(), t.circuitId, t.estado, cl.codigo(), l.emitidoEnMs(), ahora));
    }
}
