package co.edu.icesi.smartgrid.simulador;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.SplittableRandom;

public final class TerminalCampoSimulada implements Runnable {

    private static final String[] HALLAZGOS = {
            "Inspección rutinaria sin novedad",
            "Conexión directa sin medidor en acometida",
            "Medidor con sello violado",
            "Transformador con fuga de aceite",
            "Árbol en contacto con la red de media tensión"
    };

    private final String terminalId;
    private final List<String> transformadores;
    private final URI destino;
    private final HttpClient cliente = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final SplittableRandom aleatorio;

    public TerminalCampoSimulada(String terminalId, List<String> transformadores, String url, long semilla) {
        this.terminalId = terminalId;
        this.transformadores = transformadores;
        this.destino = URI.create(url);
        this.aleatorio = new SplittableRandom(semilla ^ terminalId.hashCode());
    }

    @Override
    public void run() {
        int h = aleatorio.nextInt(HALLAZGOS.length);
        String trafo = transformadores.get(aleatorio.nextInt(transformadores.size()));
        int evento = h == 1 || h == 2 ? DispositivoSimulado.EV_TAMPER : DispositivoSimulado.EV_NORMAL;
        String json = String.format("{\"terminalId\":\"%s\",\"transformerId\":\"%s\",\"timestamp\":\"%s\",\"eventCode\":%d,\"descripcion\":\"%s\"}",
                terminalId, trafo, LocalDateTime.now().format(DispositivoSimulado.FORMATO), evento, HALLAZGOS[h]);
        HttpRequest solicitud = HttpRequest.newBuilder(destino).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build();
        try {
            cliente.send(solicitud, HttpResponse.BodyHandlers.discarding());
        } catch (Exception e) {
            System.err.println("[" + terminalId + "] reporte no enviado: " + e.getMessage());
        }
    }
}
