package co.edu.icesi.smartgrid.monolito;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CatalogoEventos {

    public record Entrada(int codigo, String categoria, int prioridad, boolean generaAlarma, String estadoRed) {
    }

    private final Map<Integer, Entrada> entradas = new ConcurrentHashMap<>();

    public void recargar(BaseDatos bd) throws SQLException {
        Connection c = bd.tomar();
        try (Statement s = c.createStatement();
             ResultSet r = s.executeQuery("SELECT event_code, categoria, prioridad, genera_alarma, estado_red FROM catalogo_eventos")) {
            while (r.next()) {
                entradas.put(r.getInt(1), new Entrada(r.getInt(1), r.getString(2), r.getInt(3), r.getBoolean(4), r.getString(5)));
            }
        } finally {
            bd.devolver(c);
        }
    }

    public Entrada clasificar(int codigo) {
        return entradas.getOrDefault(codigo, new Entrada(codigo, "Evento no catalogado", 3, true, "advertencia"));
    }
}
