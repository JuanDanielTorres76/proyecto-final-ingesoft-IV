package co.edu.icesi.smartgrid.monolito;

import co.edu.icesi.smartgrid.comun.AnalisisTransformador;
import co.edu.icesi.smartgrid.comun.CargadorHistorico;
import co.edu.icesi.smartgrid.comun.Json;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.concurrent.Executors;

public final class ServidorHttp {

    private final HttpServer servidor;
    private final BaseDatos bd;
    private final EstadoRed estado;
    private final CatalogoEventos catalogo;
    private final IngestaMonoliticaI ingesta;

    public ServidorHttp(int puerto, BaseDatos bd, EstadoRed estado, CatalogoEventos catalogo, IngestaMonoliticaI ingesta) throws IOException {
        this.bd = bd;
        this.estado = estado;
        this.catalogo = catalogo;
        this.ingesta = ingesta;
        servidor = HttpServer.create(new InetSocketAddress(puerto), 0);
        servidor.setExecutor(Executors.newFixedThreadPool(4));
        servidor.createContext("/", this::pagina);
        servidor.createContext("/api/estado", ex -> responder(ex, 200, "application/json", estado.json()));
        servidor.createContext("/api/alarmas", this::alarmas);
        servidor.createContext("/api/perdidas", this::perdidas);
        servidor.createContext("/api/reportes", this::reporte);
        servidor.createContext("/api/sospechosos", this::sospechosos);
        servidor.createContext("/api/metricas", ex -> responder(ex, 200, "application/json",
                "{\"recibidos\":" + ingesta.recibidos() + ",\"alarmas\":" + ingesta.alarmas() + "}"));
    }

    public void iniciar() {
        servidor.start();
    }

    private void pagina(HttpExchange ex) throws IOException {
        String ruta = ex.getRequestURI().getPath();
        String recurso = "/".equals(ruta) ? "/web/index.html" : "/web" + ruta;
        try (InputStream in = ServidorHttp.class.getResourceAsStream(recurso)) {
            if (in == null) {
                responder(ex, 404, "text/plain", "No encontrado");
                return;
            }
            String tipo = recurso.endsWith(".js") ? "application/javascript" : "text/html; charset=utf-8";
            responder(ex, 200, tipo, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private void alarmas(HttpExchange ex) throws IOException {
        String sql = "SELECT a.id, a.transformer_id, t.circuit_id, a.meter_id, a.categoria, a.prioridad, a.estado, a.ts "
                + "FROM alarmas a JOIN transformadores t ON t.transformer_id = a.transformer_id ORDER BY a.id DESC LIMIT 50";
        consultar(ex, sql, r -> String.format("{\"id\":%d,\"transformador\":\"%s\",\"circuito\":\"%s\",\"medidor\":\"%s\",\"categoria\":\"%s\",\"prioridad\":%d,\"estado\":\"%s\",\"ts\":\"%s\"}",
                r.getLong(1), r.getString(2), r.getString(3), r.getString(4), Json.escapar(r.getString(5)), r.getInt(6), r.getString(7), r.getTimestamp(8)));
    }

    private void perdidas(HttpExchange ex) throws IOException {
        String sql = "SELECT transformer_id, circuit_id, mes, energia_macro_kwh, energia_medidores_kwh, perdida_kwh, perdida_pct, critico "
                + "FROM perdidas_mensuales WHERE anio = 2025 ORDER BY perdida_pct DESC";
        consultar(ex, sql, r -> String.format(java.util.Locale.ROOT,
                "{\"transformador\":\"%s\",\"circuito\":\"%s\",\"mes\":%d,\"macro\":%.2f,\"medidores\":%.2f,\"perdida\":%.2f,\"pct\":%.2f,\"critico\":%b}",
                r.getString(1), r.getString(2), r.getInt(3), r.getDouble(4), r.getDouble(5), r.getDouble(6), r.getDouble(7), r.getBoolean(8)));
    }

    private void sospechosos(HttpExchange ex) throws IOException {
        String sql = "SELECT meter_id, transformer_id, circuit_id, puntaje, caida_pct, fecha_cambio, eventos_tamper "
                + "FROM sospechosos WHERE anio = 2025 AND sospechoso ORDER BY puntaje DESC LIMIT 100";
        consultar(ex, sql, r -> String.format(java.util.Locale.ROOT,
                "{\"medidor\":\"%s\",\"transformador\":\"%s\",\"circuito\":\"%s\",\"puntaje\":%.1f,\"caida\":%.1f,\"desde\":\"%s\",\"tamper\":%d}",
                r.getString(1), r.getString(2), r.getString(3), r.getDouble(4), r.getDouble(5), r.getDate(6), r.getInt(7)));
    }

    private void reporte(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) {
            responder(ex, 405, "text/plain", "Use POST");
            return;
        }
        String cuerpo = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String trafo = Json.campo(cuerpo, "transformerId");
        String terminal = Json.campo(cuerpo, "terminalId");
        if (trafo == null || terminal == null || !estado.existe(trafo)) {
            responder(ex, 400, "application/json", "{\"error\":\"reporte inválido\"}");
            return;
        }
        int evento = Integer.parseInt(Json.campo(cuerpo, "eventCode"));
        Timestamp ts = new Timestamp(System.currentTimeMillis());
        Connection c = null;
        try {
            c = bd.tomar();
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO reportes_campo (terminal_id, transformer_id, ts, event_code, descripcion) VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, terminal);
                ps.setString(2, trafo);
                ps.setTimestamp(3, ts);
                ps.setInt(4, evento);
                ps.setString(5, Json.campo(cuerpo, "descripcion"));
                ps.executeUpdate();
            }
            CatalogoEventos.Entrada e = catalogo.clasificar(evento);
            if (e.generaAlarma()) {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO alarmas (transformer_id, meter_id, event_code, categoria, prioridad, ts) VALUES (?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, trafo);
                    ps.setString(2, terminal);
                    ps.setInt(3, evento);
                    ps.setString(4, e.categoria());
                    ps.setInt(5, e.prioridad());
                    ps.setTimestamp(6, ts);
                    ps.executeUpdate();
                }
                estado.aplicar(trafo, terminal, e, System.currentTimeMillis());
            }
            responder(ex, 201, "application/json", "{\"registrado\":true}");
        } catch (SQLException e) {
            responder(ex, 500, "application/json", "{\"error\":\"" + Json.escapar(e.getMessage()) + "\"}");
        } finally {
            if (c != null) {
                bd.devolver(c);
            }
        }
    }

    private interface Fila {
        String convertir(ResultSet r) throws SQLException;
    }

    private void consultar(HttpExchange ex, String sql, Fila fila) throws IOException {
        Connection c = null;
        try {
            c = bd.tomar();
            StringBuilder sb = new StringBuilder("[");
            try (PreparedStatement ps = c.prepareStatement(sql); ResultSet r = ps.executeQuery()) {
                boolean primero = true;
                while (r.next()) {
                    if (!primero) {
                        sb.append(',');
                    }
                    primero = false;
                    sb.append(fila.convertir(r));
                }
            }
            responder(ex, 200, "application/json", sb.append(']').toString());
        } catch (SQLException e) {
            responder(ex, 500, "application/json", "{\"error\":\"" + Json.escapar(e.getMessage()) + "\"}");
        } finally {
            if (c != null) {
                bd.devolver(c);
            }
        }
    }

    private static void responder(HttpExchange ex, int codigo, String tipo, String cuerpo) throws IOException {
        byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", tipo);
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.sendResponseHeaders(codigo, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
