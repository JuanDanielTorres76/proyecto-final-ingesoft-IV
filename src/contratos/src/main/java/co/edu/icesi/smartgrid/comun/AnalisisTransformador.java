package co.edu.icesi.smartgrid.comun;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AnalisisTransformador {

    public record Balance(int mes, double energiaMacroKwh, double energiaMedidoresKwh) {
    }

    public record Sospechoso(String meterId, double puntaje, double caidaPct, LocalDate fechaCambio, int eventosTamper, boolean sospechoso) {
    }

    public record Resultado(String transformerId, Balance[] balances, List<Sospechoso> ranking, int lecturas) {
    }

    private static final int VENTANA_DIAS = 30;
    private static final double CAIDA_SOSPECHOSA = 0.30;
    private static final int EV_TAMPER = 4;

    private static final String LECTURAS = "SELECT meter_id, ts, cumulative_kwh, event_code FROM lecturas "
            + "WHERE transformer_id = ? AND ts >= ? AND ts < ? ORDER BY meter_id, ts";

    private static final class Serie {
        final double[] cortes = new double[13];
        final double[] diario;
        int tamper;
        LocalDateTime anteriorTs;
        double anteriorKwh = Double.NaN;

        Serie(int dias) {
            Arrays.fill(cortes, Double.NaN);
            diario = new double[dias];
            Arrays.fill(diario, Double.NaN);
        }
    }

    private AnalisisTransformador() {
    }

    public static Resultado analizar(Connection c, String transformerId, String macromedidorId, int anio) throws SQLException {
        LocalDate inicio = LocalDate.of(anio, 1, 1);
        int dias = (int) ChronoUnit.DAYS.between(inicio, inicio.plusYears(1));
        Map<String, Serie> series = new LinkedHashMap<>();
        int lecturas = 0;
        try (PreparedStatement ps = c.prepareStatement(LECTURAS)) {
            ps.setFetchSize(5000);
            ps.setString(1, transformerId);
            ps.setTimestamp(2, Timestamp.valueOf(inicio.atStartOfDay()));
            ps.setTimestamp(3, Timestamp.valueOf(LocalDateTime.of(anio + 1, 1, 1, 1, 0)));
            try (ResultSet r = ps.executeQuery()) {
                while (r.next()) {
                    lecturas++;
                    Serie s = series.computeIfAbsent(r.getString(1), k -> new Serie(dias));
                    LocalDateTime ts = r.getTimestamp(2).toLocalDateTime();
                    double kwh = r.getDouble(3);
                    if (r.getInt(4) == EV_TAMPER) {
                        s.tamper++;
                    }
                    if (ts.getDayOfMonth() == 1 && ts.getHour() == 0) {
                        int indice = ts.getYear() == anio ? ts.getMonthValue() - 1 : 12;
                        if (Double.isNaN(s.cortes[indice])) {
                            s.cortes[indice] = kwh;
                        }
                    }
                    if (s.anteriorTs != null) {
                        int desde = (int) ChronoUnit.DAYS.between(inicio, s.anteriorTs.toLocalDate());
                        int hasta = (int) ChronoUnit.DAYS.between(inicio, ts.toLocalDate());
                        int n = Math.max(1, hasta - desde);
                        double porDia = (kwh - s.anteriorKwh) / n;
                        for (int d = desde; d < desde + n && d < dias; d++) {
                            if (d >= 0) {
                                s.diario[d] = porDia;
                            }
                        }
                    }
                    s.anteriorTs = ts;
                    s.anteriorKwh = kwh;
                }
            }
        }
        return new Resultado(transformerId, balances(series, macromedidorId), ranking(series, macromedidorId, inicio, dias), lecturas);
    }

    private static Balance[] balances(Map<String, Serie> series, String macromedidorId) {
        Balance[] b = new Balance[12];
        for (int m = 0; m < 12; m++) {
            double macro = 0;
            double medidores = 0;
            for (Map.Entry<String, Serie> e : series.entrySet()) {
                double[] v = e.getValue().cortes;
                if (Double.isNaN(v[m]) || Double.isNaN(v[m + 1])) {
                    continue;
                }
                if (e.getKey().equals(macromedidorId)) {
                    macro += v[m + 1] - v[m];
                } else {
                    medidores += v[m + 1] - v[m];
                }
            }
            b[m] = new Balance(m + 1, macro, medidores);
        }
        return b;
    }

    private static List<Sospechoso> ranking(Map<String, Serie> series, String macromedidorId, LocalDate inicio, int dias) {
        List<String> ids = new ArrayList<>();
        List<double[]> relativos = new ArrayList<>();
        for (Map.Entry<String, Serie> e : series.entrySet()) {
            if (e.getKey().equals(macromedidorId)) {
                continue;
            }
            double mediana = mediana(e.getValue().diario);
            double[] rel = new double[dias];
            for (int d = 0; d < dias; d++) {
                double v = e.getValue().diario[d];
                rel[d] = Double.isNaN(v) || mediana <= 0 ? Double.NaN : v / mediana;
            }
            ids.add(e.getKey());
            relativos.add(rel);
        }
        double[] perfil = new double[dias];
        double[] columna = new double[relativos.size()];
        for (int d = 0; d < dias; d++) {
            for (int i = 0; i < relativos.size(); i++) {
                columna[i] = relativos.get(i)[d];
            }
            perfil[d] = mediana(columna);
        }
        List<Sospechoso> resultado = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            double[] y = new double[dias];
            for (int d = 0; d < dias; d++) {
                double r = relativos.get(i)[d];
                y[d] = Double.isNaN(r) || Double.isNaN(perfil[d]) || perfil[d] <= 0 ? Double.NaN : r / perfil[d];
            }
            double mejorCaida = 0;
            int diaCambio = -1;
            for (int d = VENTANA_DIAS; d <= dias - VENTANA_DIAS; d++) {
                double antes = promedio(y, d - VENTANA_DIAS, d);
                double despues = promedio(y, d, d + VENTANA_DIAS);
                if (antes > 0 && !Double.isNaN(despues)) {
                    double caida = 1 - despues / antes;
                    if (caida > mejorCaida) {
                        mejorCaida = caida;
                        diaCambio = d;
                    }
                }
            }
            int tamper = series.get(ids.get(i)).tamper;
            double puntaje = mejorCaida * 100 + 10 * Math.min(tamper, 2);
            resultado.add(new Sospechoso(ids.get(i), puntaje, mejorCaida * 100,
                    diaCambio < 0 ? null : inicio.plusDays(diaCambio), tamper, mejorCaida >= CAIDA_SOSPECHOSA));
        }
        resultado.sort((a, b) -> Double.compare(b.puntaje(), a.puntaje()));
        return resultado;
    }

    private static double promedio(double[] v, int desde, int hasta) {
        double suma = 0;
        int n = 0;
        for (int i = desde; i < hasta; i++) {
            if (!Double.isNaN(v[i])) {
                suma += v[i];
                n++;
            }
        }
        return n < (hasta - desde) / 2 ? Double.NaN : suma / n;
    }

    private static double mediana(double[] valores) {
        double[] v = Arrays.stream(valores).filter(x -> !Double.isNaN(x)).sorted().toArray();
        if (v.length == 0) {
            return Double.NaN;
        }
        return v.length % 2 == 1 ? v[v.length / 2] : (v[v.length / 2 - 1] + v[v.length / 2]) / 2;
    }
}
