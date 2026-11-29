package co.edu.icesi.smartgrid.simulador;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.SplittableRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TerminalCampoSimulada implements Runnable {

    private static final String[] HALLAZGOS = {
            "Inspección rutinaria sin novedad",
            "Conexión directa sin medidor en acometida",
            "Medidor con sello violado",
            "Transformador con fuga de aceite",
            "Árbol en contacto con la red de media tensión"
    };
    private static final Pattern TOKEN = Pattern.compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern EXPIRA = Pattern.compile("\"expires_in\"\\s*:\\s*(\\d+)");

    private final String terminalId;
    private final List<String> transformadores;
    private final URI destino;
    private final String tokenUrl;
    private final String clientId;
    private final String clientSecret;
    private final HttpClient cliente = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final SplittableRandom aleatorio;
    private String token;
    private long tokenVenceMs;

    public TerminalCampoSimulada(String terminalId, List<String> transformadores, String url, long semilla,
                                 String tokenUrl, String clientId, String clientSecret) {
        this.terminalId = terminalId;
        this.transformadores = transformadores;
        this.destino = URI.create(url);
        this.aleatorio = new SplittableRandom(semilla ^ terminalId.hashCode());
        this.tokenUrl = tokenUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    @Override
    public void run() {
        int h = aleatorio.nextInt(HALLAZGOS.length);
        String trafo = transformadores.get(aleatorio.nextInt(transformadores.size()));
        int evento = h == 1 || h == 2 ? DispositivoSimulado.EV_TAMPER : DispositivoSimulado.EV_NORMAL;
        String json = String.format("{\"terminalId\":\"%s\",\"transformerId\":\"%s\",\"timestamp\":\"%s\",\"eventCode\":%d,\"descripcion\":\"%s\",\"emitidoEnMs\":%d}",
                terminalId, trafo, LocalDateTime.now().format(DispositivoSimulado.FORMATO), evento, HALLAZGOS[h], System.currentTimeMillis());
        try {
            int estado = enviar(json);
            if (estado == 401 && !tokenUrl.isBlank()) {
                token = null;
                estado = enviar(json);
            }
            if (estado >= 400) {
                System.err.println("[" + terminalId + "] reporte rechazado con HTTP " + estado);
            }
        } catch (Exception e) {
            System.err.println("[" + terminalId + "] reporte no enviado: " + e.getMessage());
        }
    }

    private int enviar(String json) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(destino).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
        if (!tokenUrl.isBlank()) {
            b.header("Authorization", "Bearer " + token());
        }
        return cliente.send(b.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private String token() throws Exception {
        if (token != null && System.currentTimeMillis() < tokenVenceMs) {
            return token;
        }
        String cuerpo = "grant_type=client_credentials&client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                + "&client_secret=" + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8);
        HttpRequest solicitud = HttpRequest.newBuilder(URI.create(tokenUrl)).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build();
        String respuesta = cliente.send(solicitud, HttpResponse.BodyHandlers.ofString()).body();
        Matcher t = TOKEN.matcher(respuesta);
        if (!t.find()) {
            throw new IllegalStateException("No se obtuvo token: " + respuesta);
        }
        Matcher e = EXPIRA.matcher(respuesta);
        long segundos = e.find() ? Long.parseLong(e.group(1)) : 60;
        token = t.group(1);
        tokenVenceMs = System.currentTimeMillis() + Math.max(10, segundos - 10) * 1000;
        return token;
    }
}
