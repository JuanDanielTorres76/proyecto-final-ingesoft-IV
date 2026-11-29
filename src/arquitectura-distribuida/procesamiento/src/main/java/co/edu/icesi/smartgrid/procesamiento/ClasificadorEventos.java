package co.edu.icesi.smartgrid.procesamiento;

import co.edu.icesi.smartgrid.comun.PoolConexiones;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ClasificadorEventos {

    public record Clasificacion(int codigo, String categoria, int prioridad, boolean generaAlarma, String estadoRed) {
    }

    private static final long RECARGA_MS = 30_000;

    private final PoolConexiones bd;
    private final Map<Integer, Clasificacion> catalogo = new ConcurrentHashMap<>();
    private volatile long ultimaCarga;

    public ClasificadorEventos(PoolConexiones bd) throws SQLException {
        this.bd = bd;
        recargar();
    }

    public Clasificacion clasificar(int codigo) {
        if (System.currentTimeMillis() - ultimaCarga > RECARGA_MS) {
            try {
                recargar();
            } catch (SQLException e) {
                System.err.println("No se pudo recargar el catálogo de eventos: " + e.getMessage());
            }
        }
        return catalogo.getOrDefault(codigo, new Clasificacion(codigo, "Evento no catalogado", 3, true, "advertencia"));
    }

    private synchronized void recargar() throws SQLException {
        Connection c = bd.tomar();
        try (Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT event_code, categoria, prioridad, genera_alarma, estado_red FROM catalogo_eventos")) {
            while (r.next()) {
                catalogo.put(r.getInt(1), new Clasificacion(r.getInt(1), r.getString(2), r.getInt(3), r.getBoolean(4), r.getString(5)));
            }
            ultimaCarga = System.currentTimeMillis();
        } finally {
            bd.devolver(c);
        }
    }
}
