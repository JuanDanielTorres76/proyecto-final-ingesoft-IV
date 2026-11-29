package co.edu.icesi.smartgrid.api;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ConsultaCalidadServiceImpl implements ConsultaCalidadService {

    private static final String INDICES = "SELECT count(DISTINCT date(l.ts)) FILTER (WHERE l.event_code = 3) AS dias_con_corte, "
            + "count(*) FILTER (WHERE l.event_code = 3) AS eventos_corte, "
            + "count(*) FILTER (WHERE l.event_code = 2) AS caidas_tension "
            + "FROM lecturas l JOIN transformadores t ON t.transformer_id = l.transformer_id "
            + "WHERE t.circuit_id = ? AND l.ts >= ? AND l.ts < ? AND l.event_code IN (2, 3)";

    private static final String CORTES = "SELECT ts, cumulative_kwh FROM lecturas WHERE meter_id = ? AND ts >= ? AND ts < ? "
            + "AND EXTRACT(DAY FROM ts) = 1 AND EXTRACT(HOUR FROM ts) = 0 ORDER BY ts";

    private final JdbcTemplate jdbc;

    public ConsultaCalidadServiceImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, Object> indicesCalidad(String circuitId, int anio) {
        Integer usuarios = jdbc.queryForObject("SELECT count(*) FROM medidores WHERE circuit_id = ?", Integer.class, circuitId);
        Map<String, Object> r = new LinkedHashMap<>();
        jdbc.query(INDICES, fila -> {
            long eventos = fila.getLong("eventos_corte");
            r.put("circuito", circuitId);
            r.put("anio", anio);
            r.put("usuarios", usuarios);
            r.put("interrupciones", fila.getLong("dias_con_corte"));
            r.put("usuariosAfectados", eventos);
            r.put("saifi", usuarios == null || usuarios == 0 ? 0 : Math.round(eventos * 1000.0 / usuarios) / 1000.0);
            r.put("caidasTension", fila.getLong("caidas_tension"));
        }, circuitId, Timestamp.valueOf(LocalDateTime.of(anio, 1, 1, 0, 0)), Timestamp.valueOf(LocalDateTime.of(anio + 1, 1, 1, 0, 0)));
        return r;
    }

    @Override
    public List<Map<String, Object>> historialConsumo(String meterId, int anio) {
        List<double[]> cortes = jdbc.query(CORTES, (f, i) -> new double[]{f.getTimestamp(1).toLocalDateTime().getMonthValue(),
                f.getTimestamp(1).toLocalDateTime().getYear(), f.getDouble(2)}, meterId,
                Timestamp.valueOf(LocalDateTime.of(anio, 1, 1, 0, 0)), Timestamp.valueOf(LocalDateTime.of(anio + 1, 1, 1, 1, 0)));
        List<Map<String, Object>> meses = new ArrayList<>();
        for (int i = 0; i + 1 < cortes.size(); i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("mes", (int) cortes.get(i)[0]);
            m.put("consumoKwh", Math.round((cortes.get(i + 1)[2] - cortes.get(i)[2]) * 100) / 100.0);
            meses.add(m);
        }
        return meses;
    }
}
