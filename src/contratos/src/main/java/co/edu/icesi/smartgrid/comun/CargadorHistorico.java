package co.edu.icesi.smartgrid.comun;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public final class CargadorHistorico {

    private CargadorHistorico() {
    }

    public static void cargar(Connection c, String carpetaServidor, int anio) throws SQLException {
        long inicio = System.currentTimeMillis();
        try (Statement s = c.createStatement()) {
            s.execute("TRUNCATE sospechosos, perdidas_mensuales, alarmas, reportes_campo, lecturas, medidores, transformadores, circuitos");
            copiar(s, "circuitos", "circuit_id, nombre, subestacion, zona, latitud, longitud, estrato_predominante", carpetaServidor + "/circuitos.csv");
            copiar(s, "transformadores", "transformer_id, circuit_id, capacidad_kva, macromedidor_id, latitud, longitud, fecha_instalacion", carpetaServidor + "/transformadores.csv");
            copiar(s, "medidores", "meter_id, transformer_id, circuit_id, tipo_cliente, estrato, latitud, longitud", carpetaServidor + "/medidores.csv");
            String columnas = "meter_id, transformer_id, ts, voltage_rms, active_power, cumulative_kwh, event_code";
            copiar(s, "lecturas", columnas, carpetaServidor + "/lecturas_medidores_" + anio + ".csv");
            copiar(s, "lecturas", columnas, carpetaServidor + "/lecturas_macromedidores_" + anio + ".csv");
            s.execute("ANALYZE");
            try (var r = s.executeQuery("SELECT (SELECT count(*) FROM lecturas), (SELECT count(*) FROM medidores), (SELECT count(*) FROM transformadores)")) {
                r.next();
                System.out.printf("Histórico cargado: %,d lecturas, %d medidores, %d transformadores en %d ms%n",
                        r.getLong(1), r.getLong(2), r.getLong(3), System.currentTimeMillis() - inicio);
            }
        }
    }

    private static void copiar(Statement s, String tabla, String columnas, String archivo) throws SQLException {
        s.execute("COPY " + tabla + " (" + columnas + ") FROM '" + archivo + "' WITH (FORMAT csv, HEADER true)");
    }
}
