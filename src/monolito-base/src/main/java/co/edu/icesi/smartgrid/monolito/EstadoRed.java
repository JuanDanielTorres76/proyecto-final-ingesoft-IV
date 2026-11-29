package co.edu.icesi.smartgrid.monolito;

import co.edu.icesi.smartgrid.comun.AnalisisTransformador;
import co.edu.icesi.smartgrid.comun.CargadorHistorico;
import co.edu.icesi.smartgrid.comun.Json;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class EstadoRed {

    private static final long EXPIRA_ADVERTENCIA_MS = 300_000;
    private static final long EXPIRA_FRAUDE_MS = 1_800_000;

    public static final class Transformador {
        final String id;
        final String circuitId;
        final String macromedidorId;
        final double lat;
        final double lon;
        int medidores;
        String estado = "normal";
        int evento;
        long emitidoEnMs;
        long actualizadoEnMs;
        final Set<String> enCorte = new HashSet<>();

        Transformador(String id, String circuitId, String macromedidorId, double lat, double lon) {
            this.id = id;
            this.circuitId = circuitId;
            this.macromedidorId = macromedidorId;
            this.lat = lat;
            this.lon = lon;
        }
    }

    public record Circuito(String id, String nombre, double lat, double lon) {
    }

    private final Map<String, Transformador> transformadores = new LinkedHashMap<>();
    private final Map<String, Circuito> circuitos = new LinkedHashMap<>();
    private long version;

    public synchronized void cargar(BaseDatos bd) throws SQLException {
        Connection c = bd.tomar();
        try (Statement s = c.createStatement()) {
            try (ResultSet r = s.executeQuery("SELECT circuit_id, nombre, latitud, longitud FROM circuitos ORDER BY circuit_id")) {
                while (r.next()) {
                    circuitos.put(r.getString(1), new Circuito(r.getString(1), r.getString(2), r.getDouble(3), r.getDouble(4)));
                }
            }
            try (ResultSet r = s.executeQuery("SELECT transformer_id, circuit_id, macromedidor_id, latitud, longitud FROM transformadores ORDER BY transformer_id")) {
                while (r.next()) {
                    transformadores.put(r.getString(1), new Transformador(r.getString(1), r.getString(2), r.getString(3), r.getDouble(4), r.getDouble(5)));
                }
            }
            try (ResultSet r = s.executeQuery("SELECT transformer_id, count(*) FROM medidores GROUP BY transformer_id")) {
                while (r.next()) {
                    Transformador t = transformadores.get(r.getString(1));
                    if (t != null) {
                        t.medidores = r.getInt(2);
                    }
                }
            }
        } finally {
            bd.devolver(c);
        }
    }

    public synchronized boolean existe(String transformerId) {
        return transformadores.containsKey(transformerId);
    }

    public synchronized void aplicar(String transformerId, String meterId, CatalogoEventos.Entrada evento, long emitidoEnMs) {
        Transformador t = transformadores.get(transformerId);
        if (t == null) {
            return;
        }
        long ahora = System.currentTimeMillis();
        String anterior = t.estado;
        switch (evento.estadoRed()) {
            case "corte" -> {
                t.enCorte.add(meterId);
                boolean macro = meterId.equals(t.macromedidorId);
                if (macro || t.enCorte.size() >= Math.max(1, (int) Math.ceil(t.medidores * 0.3))) {
                    t.estado = "corte";
                }
            }
            case "fraude" -> {
                if (!"corte".equals(t.estado)) {
                    t.estado = "fraude";
                }
            }
            case "advertencia" -> {
                if ("normal".equals(t.estado) && meterId.equals(t.macromedidorId)) {
                    t.estado = "advertencia";
                }
            }
            default -> {
                t.enCorte.remove(meterId);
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
        if (!t.estado.equals(anterior)) {
            t.evento = evento.codigo();
            t.emitidoEnMs = emitidoEnMs;
            t.actualizadoEnMs = ahora;
            version++;
        }
    }

    public synchronized String json() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"version\":").append(version).append(",\"generadoEnMs\":").append(System.currentTimeMillis());
        sb.append(",\"transformadores\":[");
        boolean primero = true;
        Map<String, String> estadoCircuito = new LinkedHashMap<>();
        for (Transformador t : transformadores.values()) {
            if (!primero) {
                sb.append(',');
            }
            primero = false;
            sb.append("{\"id\":\"").append(t.id).append("\",\"circuito\":\"").append(t.circuitId)
              .append("\",\"lat\":").append(t.lat).append(",\"lon\":").append(t.lon)
              .append(",\"estado\":\"").append(t.estado).append("\",\"evento\":").append(t.evento)
              .append(",\"emitidoEnMs\":").append(t.emitidoEnMs).append(",\"actualizadoEnMs\":").append(t.actualizadoEnMs).append('}');
            estadoCircuito.merge(t.circuitId, t.estado, EstadoRed::peor);
        }
        sb.append("],\"circuitos\":[");
        List<String> partes = new ArrayList<>();
        for (Circuito c : circuitos.values()) {
            partes.add("{\"id\":\"" + c.id() + "\",\"nombre\":\"" + Json.escapar(c.nombre()) + "\",\"estado\":\""
                    + estadoCircuito.getOrDefault(c.id(), "normal") + "\"}");
        }
        sb.append(String.join(",", partes)).append("]}");
        return sb.toString();
    }

    private static String peor(String a, String b) {
        return rango(a) >= rango(b) ? a : b;
    }

    private static int rango(String estado) {
        return switch (estado) {
            case "corte" -> 3;
            case "fraude" -> 2;
            case "advertencia" -> 1;
            default -> 0;
        };
    }

    public synchronized int transformadores() {
        return transformadores.size();
    }
}
