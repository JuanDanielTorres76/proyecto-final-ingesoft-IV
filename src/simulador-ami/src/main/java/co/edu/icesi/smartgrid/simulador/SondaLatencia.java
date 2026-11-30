package co.edu.icesi.smartgrid.simulador;

import java.io.IOException;
import java.io.PrintWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SondaLatencia {

    private static final Pattern TRAFO = Pattern.compile("\\{\"id\":\"([^\"]+)\"[^}]*?\"estado\":\"([a-z]+)\"[^}]*?\"emitidoEnMs\":(\\d+)");
    private static final Pattern EMITIDO = Pattern.compile("\"emitidoEnMs\"\\s*:\\s*(\\d+)");
    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ESTADO = Pattern.compile("\"estado\"\\s*:\\s*\"([^\"]+)\"");

    private record Muestra(long recibidoEnMs, String transformador, String estado, long latenciaMs) {
    }

    private final List<Muestra> muestras = Collections.synchronizedList(new ArrayList<>());

    public static void main(String[] args) throws Exception {
        Map<String, String> p = new HashMap<>(Map.of(
                "modo", "polling",
                "url", "http://localhost:8080/api/estado",
                "intervalo", "2000",
                "duracion", "90",
                "operador", "todos",
                "salida", "resultados",
                "etiqueta", "sonda_" + System.currentTimeMillis()));
        for (int i = 0; i + 1 < args.length; i += 2) {
            String clave = args[i].replace("--", "");
            if (!p.containsKey(clave)) {
                throw new IllegalArgumentException("Parámetro desconocido: " + args[i]);
            }
            p.put(clave, args[i + 1]);
        }
        SondaLatencia sonda = new SondaLatencia();
        long finMs = System.currentTimeMillis() + Long.parseLong(p.get("duracion")) * 1000;
        System.out.printf("Sonda de latencia: modo=%s url=%s duracion=%ss%n", p.get("modo"), p.get("url"), p.get("duracion"));
        if ("websocket".equals(p.get("modo"))) {
            sonda.websocket(p.get("url"), p.get("operador"), finMs);
        } else {
            sonda.polling(p.get("url"), Long.parseLong(p.get("intervalo")), finMs);
        }
        sonda.escribir(Path.of(p.get("salida")), p.get("etiqueta"), p.get("modo"));
    }

    private void polling(String url, long intervaloMs, long finMs) throws Exception {
        HttpClient cliente = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        HttpRequest solicitud = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5)).GET().build();
        Map<String, String> vistos = new HashMap<>();
        boolean primera = true;
        while (System.currentTimeMillis() < finMs) {
            long inicio = System.currentTimeMillis();
            try {
                String cuerpo = cliente.send(solicitud, HttpResponse.BodyHandlers.ofString()).body();
                long ahora = System.currentTimeMillis();
                Matcher m = TRAFO.matcher(cuerpo);
                while (m.find()) {
                    String clave = m.group(2) + "@" + m.group(3);
                    String anterior = vistos.put(m.group(1), clave);
                    long emitido = Long.parseLong(m.group(3));
                    if (!primera && emitido > 0 && !clave.equals(anterior)) {
                        muestras.add(new Muestra(ahora, m.group(1), m.group(2), ahora - emitido));
                    }
                }
                primera = false;
            } catch (IOException e) {
                System.err.println("Consulta fallida: " + e.getMessage());
            }
            Thread.sleep(Math.max(0, intervaloMs - (System.currentTimeMillis() - inicio)));
        }
    }

    private void websocket(String url, String operador, long finMs) throws Exception {
        StringBuilder acumulado = new StringBuilder();
        WebSocket.Listener oyente = new WebSocket.Listener() {
            @Override
            public CompletionStage<?> onText(WebSocket ws, CharSequence datos, boolean ultimo) {
                acumulado.append(datos);
                int fin;
                while ((fin = acumulado.indexOf("\u0000")) >= 0) {
                    procesarTrama(acumulado.substring(0, fin));
                    acumulado.delete(0, fin + 1);
                }
                ws.request(1);
                return CompletableFuture.completedFuture(null);
            }
        };
        WebSocket ws = null;
        for (int intento = 1; ws == null; intento++) {
            try {
                ws = HttpClient.newHttpClient().newWebSocketBuilder()
                        .connectTimeout(Duration.ofSeconds(5)).buildAsync(URI.create(url), oyente).join();
            } catch (java.util.concurrent.CompletionException e) {
                if (intento >= 30 || System.currentTimeMillis() > finMs) {
                    throw e;
                }
                System.out.printf("WebSocket no disponible (intento %d): %s%n", intento, e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
                Thread.sleep(2000);
            }
        }
        ws.sendText("CONNECT\naccept-version:1.2\nhost:localhost\nheart-beat:0,0\n\n\u0000", true).join();
        Thread.sleep(500);
        ws.sendText("SUBSCRIBE\nid:sonda-0\ndestination:/topic/operador/" + operador + "\n\n\u0000", true).join();
        while (System.currentTimeMillis() < finMs) {
            Thread.sleep(500);
        }
        ws.sendText("DISCONNECT\n\n\u0000", true);
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "fin").join();
    }

    private void procesarTrama(String trama) {
        if (!trama.trim().startsWith("MESSAGE")) {
            return;
        }
        long ahora = System.currentTimeMillis();
        Matcher e = EMITIDO.matcher(trama);
        Matcher i = ID.matcher(trama);
        Matcher s = ESTADO.matcher(trama);
        if (e.find()) {
            long emitido = Long.parseLong(e.group(1));
            muestras.add(new Muestra(ahora, i.find() ? i.group(1) : "", s.find() ? s.group(1) : "", ahora - emitido));
        }
    }

    private void escribir(Path carpeta, String etiqueta, String modo) throws IOException {
        Files.createDirectories(carpeta);
        List<Long> lat = new ArrayList<>();
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(carpeta.resolve(etiqueta + "_latencia.csv"), StandardCharsets.UTF_8))) {
            w.println("recibido_en_ms,transformador,estado,latencia_ms");
            synchronized (muestras) {
                for (Muestra m : muestras) {
                    w.printf("%d,%s,%s,%d%n", m.recibidoEnMs(), m.transformador(), m.estado(), m.latenciaMs());
                    lat.add(m.latenciaMs());
                }
            }
        }
        Collections.sort(lat);
        String resumen = String.format(Locale.ROOT, "modo=%s muestras=%d p50=%d ms p95=%d ms p99=%d ms max=%d ms",
                modo, lat.size(), p(lat, 50), p(lat, 95), p(lat, 99), lat.isEmpty() ? 0 : lat.get(lat.size() - 1));
        Files.writeString(carpeta.resolve(etiqueta + "_latencia_resumen.txt"), resumen + System.lineSeparator());
        System.out.println("Sonda: " + resumen);
    }

    private static long p(List<Long> o, int percentil) {
        if (o.isEmpty()) {
            return 0;
        }
        int i = (int) Math.ceil(percentil / 100.0 * o.size()) - 1;
        return o.get(Math.max(0, Math.min(o.size() - 1, i)));
    }
}
