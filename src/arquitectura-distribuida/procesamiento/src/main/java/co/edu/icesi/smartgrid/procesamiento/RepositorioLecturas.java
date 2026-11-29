package co.edu.icesi.smartgrid.procesamiento;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

public final class RepositorioLecturas {

    private static final String UPSERT = "INSERT INTO lecturas (meter_id, transformer_id, ts, voltage_rms, active_power, cumulative_kwh, event_code) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (meter_id, ts) DO NOTHING";

    public int guardar(Connection c, List<Lectura> lecturas) throws SQLException {
        int nuevas = 0;
        try (PreparedStatement ps = c.prepareStatement(UPSERT)) {
            for (Lectura l : lecturas) {
                ps.setString(1, l.meterId());
                ps.setString(2, l.transformerId());
                ps.setTimestamp(3, l.ts());
                ps.setDouble(4, l.voltageRms());
                ps.setDouble(5, l.activePower());
                ps.setDouble(6, l.cumulativeKwh());
                ps.setInt(7, l.eventCode());
                ps.addBatch();
            }
            for (int n : ps.executeBatch()) {
                nuevas += Math.max(0, n);
            }
        }
        return nuevas;
    }
}
