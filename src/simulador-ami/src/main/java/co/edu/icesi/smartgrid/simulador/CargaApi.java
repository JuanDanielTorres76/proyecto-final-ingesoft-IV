package co.edu.icesi.smartgrid.simulador;

import java.io.IOException;
import java.io.PrintWriter;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CargaApi {

    private static final Pattern TOKEN = Pattern.compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"");

    private record Resultado(String fase, String tipo, int estado, long latenciaMs) {
    }

    private record Solicitud(String tipo, String token) {
    }

    private final HttpClient cliente = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .executor(Executors.newFixedThreadPool(64))
            .build();
    private final ConcurrentLinkedQueue<Resultado> resultados = new ConcurrentLinkedQueue<>();
    private final String url;

    private CargaApi(String url) {
        this.url = url;
    }

    public static void main(String[] args) {
        try {
            ejecutar(args);
            System.exit(0);
        } catch (Exception e) {
            System.err.println("CargaApi falló: " + e);
            System.exit(1);
        }
    }

    private static void ejecutar(String[] args) throws Exception {
        Map<String, String> p = new HashMap<>(Map.of(
                "url", "http://localhost:8082/v1/calidad/C03",
                "token-url", "http://localhost:8180/realms/smartgrid/protocol/openid-connect/token",
                "tasa", "200",
                "duracion", "40",
                "rafaga-tasa", "250",
                "rafaga-duracion", "20",
                "salida", "resultados",
                "etiqueta", "qaw4a"));
        for (int i = 0; i + 1 < args.length; i += 2) {
            p.put(args[i].replaceFirst("^--", ""), args[i + 1]);
        }
        CargaApi carga = new CargaApi(p.get("url"));
        String regulador = carga.token(p.get("token-url"), "regulador-creg", "regulador-secreto");
        String ciudadana = carga.token(p.get("token-url"), "app-ciudadana", "ciudadana-secreto");
        String invalido = regulador.substring(0, regulador.length() - 6) + "AAAAAA";

        int tasa = Integer.parseInt(p.get("tasa"));
        List<Solicitud> mezcla = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            mezcla.add(new Solicitud("valida-regulador", regulador));
            mezcla.add(new Solicitud("valida-ciudadana", ciudadana));
        }
        mezcla.add(new Solicitud("sin-token", null));
        mezcla.add(new Solicitud("token-invalido", invalido));
        carga.fase("mixta", mezcla, tasa, Integer.parseInt(p.get("duracion")));
        carga.fase("rafaga", List.of(new Solicitud("rafaga-regulador", regulador)),
                Integer.parseInt(p.get("rafaga-tasa")), Integer.parseInt(p.get("rafaga-duracion")));
        Thread.sleep(3000);
        carga.escribir(Path.of(p.get("salida")), p.get("etiqueta"));
    }

    private String token(String tokenUrl, String id, String secreto) throws InterruptedException {
        Exception ultimo = null;
        for (int intento = 1; intento <= 10; intento++) {
            try {
                return pedirToken(tokenUrl, id, secreto);
            } catch (IOException | IllegalStateException e) {
                ultimo = e;
                System.out.printf("Token de %s no disponible (intento %d): %s%n", id, intento, e.getMessage());
                Thread.sleep(5000);
            }
        }
        throw new IllegalStateException("No se obtuvo token para " + id + " tras 10 intentos", ultimo);
    }

    private String pedirToken(String tokenUrl, String id, String secreto) throws IOException, InterruptedException {
        String cuerpo = "grant_type=client_credentials&client_id=" + URLEncoder.encode(id, StandardCharsets.UTF_8)
                + "&client_secret=" + URLEncoder.encode(secreto, StandardCharsets.UTF_8);
        HttpResponse<String> r = cliente.send(HttpRequest.newBuilder(URI.create(tokenUrl)).timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build(), HttpResponse.BodyHandlers.ofString());
        Matcher m = TOKEN.matcher(r.body());
        if (!m.find()) {
            throw new IllegalStateException("No se obtuvo token para " + id + ": HTTP " + r.statusCode());
        }
        return m.group(1);
    }

    private void fase(String nombre, List<Solicitud> mezcla, int tasa, int segundos) {
        long total = (long) tasa * segundos;
        long inicio = System.nanoTime();
        long paso = 1_000_000_000L / tasa;
        List<CompletableFuture<Void>> pendientes = new ArrayList<>();
        for (long i = 0; i < total; i++) {
            long objetivo = inicio + i * paso;
            long espera = objetivo - System.nanoTime();
            if (espera > 0) {
                LockSupport.parkNanos(espera);
            }
            Solicitud s = mezcla.get((int) (i % mezcla.size()));
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET();
            if (s.token() != null) {
                b.header("Authorization", "Bearer " + s.token());
            }
            long enviado = System.nanoTime();
            pendientes.add(cliente.sendAsync(b.build(), HttpResponse.BodyHandlers.discarding())
                    .handle((r, e) -> {
                        resultados.add(new Resultado(nombre, s.tipo(), r == null ? 0 : r.statusCode(),
                                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - enviado)));
                        return null;
                    }));
        }
        CompletableFuture.allOf(pendientes.toArray(new CompletableFuture[0])).join();
        System.out.printf("Fase %s: %d solicitudes a %d/s%n", nombre, total, tasa);
    }

    private void escribir(Path carpeta, String etiqueta) throws IOException {
        Files.createDirectories(carpeta);
        Map<String, List<Long>> latencias = new TreeMap<>();
        Map<String, Integer> conteos = new TreeMap<>();
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(carpeta.resolve(etiqueta + "_solicitudes.csv"), StandardCharsets.UTF_8))) {
            w.println("fase,tipo,estado,latencia_ms");
            for (Resultado r : resultados) {
                w.println(r.fase() + "," + r.tipo() + "," + r.estado() + "," + r.latenciaMs());
                conteos.merge(r.fase() + "," + r.tipo() + "," + r.estado(), 1, Integer::sum);
                if (r.estado() == 200) {
                    latencias.computeIfAbsent(r.fase(), k -> new ArrayList<>()).add(r.latenciaMs());
                }
            }
        }
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(carpeta.resolve(etiqueta + "_resumen.csv"), StandardCharsets.UTF_8))) {
            w.println("fase,tipo,estado,solicitudes");
            conteos.forEach((k, v) -> w.println(k + "," + v));
        }
        StringBuilder sb = new StringBuilder("API:");
        conteos.forEach((k, v) -> sb.append(' ').append(k.replace(',', '/')).append('=').append(v));
        latencias.forEach((fase, l) -> {
            l.sort(Long::compare);
            sb.append(String.format(" | %s 200 p50=%d ms p95=%d ms", fase, l.get(l.size() / 2), l.get((int) Math.min(l.size() - 1, Math.ceil(l.size() * 0.95) - 1))));
        });
        System.out.println(sb);
    }
}
