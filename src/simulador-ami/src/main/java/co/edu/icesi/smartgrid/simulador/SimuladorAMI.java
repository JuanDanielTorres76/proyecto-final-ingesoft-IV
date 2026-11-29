package co.edu.icesi.smartgrid.simulador;

import co.edu.icesi.smartgrid.ami.IngestaAMIPrx;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.Properties;
import com.zeroc.Ice.Util;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class SimuladorAMI {

    public static void main(String[] args) throws Exception {
        Configuracion conf = Configuracion.desdeArgumentos(args);
        Topologia topologia = Topologia.cargar(Path.of(conf.texto("datos")));
        long semilla = conf.largo("semilla");

        List<Topologia.Medidor> medidores = topologia.medidoresEscalados(conf.entero("medidores"));
        Map<String, List<DispositivoSimulado>> porTrafo = new LinkedHashMap<>();
        Map<String, List<SmartMeterSimulado>> metersPorTrafo = new LinkedHashMap<>();
        for (Topologia.Medidor m : medidores) {
            SmartMeterSimulado sm = new SmartMeterSimulado(m, semilla);
            porTrafo.computeIfAbsent(m.transformerId(), k -> new ArrayList<>()).add(sm);
            metersPorTrafo.computeIfAbsent(m.transformerId(), k -> new ArrayList<>()).add(sm);
        }
        for (Topologia.Transformador t : topologia.transformadores().values()) {
            MacromedidorSimulado macro = new MacromedidorSimulado(t, semilla);
            macro.asociar(metersPorTrafo.getOrDefault(t.id(), List.of()), topologia.medidoresOriginales(t.id()));
            porTrafo.computeIfAbsent(t.id(), k -> new ArrayList<>()).add(macro);
        }
        int totalDispositivos = porTrafo.values().stream().mapToInt(List::size).sum();

        InitializationData init = new InitializationData();
        init.properties = Util.createProperties();
        Properties p = init.properties;
        p.setProperty("Ice.Default.InvocationTimeout", conf.texto("timeout"));
        p.setProperty("Ice.MessageSizeMax", "65536");
        p.setProperty("Ice.ThreadPool.Client.Size", conf.texto("hilos"));
        p.setProperty("Ice.Warn.Connections", "0");

        try (Communicator communicator = Util.initialize(init)) {
            IngestaAMIPrx ingesta = conectar(communicator, conf.texto("endpoint"));
            long inicio = System.currentTimeMillis();
            ControlEscenario escenario = new ControlEscenario(conf, totalDispositivos, inicio);
            ControlFallas fallas = new ControlFallas(conf.texto("falla-red"), inicio);
            Metricas metricas = new Metricas(inicio);
            boolean confiable = conf.booleano("confiable");
            Path carpetaBuffer = Path.of(conf.texto("salida"), "buffer", conf.texto("etiqueta"));

            List<ConcentradorSimulado> concentradores = new ArrayList<>();
            for (Map.Entry<String, List<DispositivoSimulado>> e : porTrafo.entrySet()) {
                BufferStoreForward buffer = confiable ? new BufferStoreForward(carpetaBuffer.resolve(e.getKey())) : null;
                concentradores.add(new ConcentradorSimulado(e.getKey(), e.getValue(), ingesta, escenario, fallas,
                        metricas, buffer, conf.entero("lote"), semilla));
            }

            System.out.printf("Simulador AMI: escenario=%s dispositivos=%d concentradores=%d confiable=%s duracion=%ds endpoint=%s%n",
                    escenario.tipo(), totalDispositivos, concentradores.size(), confiable, escenario.duracionMs() / 1000,
                    conf.texto("endpoint"));

            ScheduledExecutorService planificador = Executors.newScheduledThreadPool(conf.entero("hilos"));
            long intervalo = conf.largo("intervalo-lote");
            for (int i = 0; i < concentradores.size(); i++) {
                planificador.scheduleWithFixedDelay(concentradores.get(i), (i * intervalo) / concentradores.size(),
                        intervalo, TimeUnit.MILLISECONDS);
            }
            if (!conf.texto("url-reportes").isBlank()) {
                Map<String, List<String>> trafosPorCircuito = new LinkedHashMap<>();
                topologia.transformadores().values().forEach(t ->
                        trafosPorCircuito.computeIfAbsent(t.circuitId(), k -> new ArrayList<>()).add(t.id()));
                for (Map.Entry<String, List<String>> e : trafosPorCircuito.entrySet()) {
                    planificador.scheduleWithFixedDelay(new TerminalCampoSimulada("TERM-" + e.getKey(), e.getValue(),
                            conf.texto("url-reportes"), semilla, conf.texto("token-url"), conf.texto("client-id"),
                            conf.texto("client-secret")), 10, 60, TimeUnit.SECONDS);
                }
            }

            long finGeneracion = inicio + escenario.duracionMs();
            while (System.currentTimeMillis() < finGeneracion) {
                Thread.sleep(5000);
                System.out.println("  " + metricas.resumenConsola(pendientes(concentradores)));
            }
            escenario.detenerGeneracion();
            long limiteDrenado = System.currentTimeMillis() + conf.largo("drenado") * 1000;
            while (pendientes(concentradores) > 0 && System.currentTimeMillis() < limiteDrenado) {
                Thread.sleep(1000);
            }
            planificador.shutdown();
            planificador.awaitTermination(10, TimeUnit.SECONDS);

            int pendientes = pendientes(concentradores);
            metricas.escribir(Path.of(conf.texto("salida")), conf.texto("etiqueta"), conf.todos(), pendientes);
            System.out.println("Resultado: " + metricas.resumenConsola(pendientes));
            System.out.println("Archivos: " + Path.of(conf.texto("salida"), conf.texto("etiqueta") + "_resumen.csv")
                    + " y " + Path.of(conf.texto("salida"), conf.texto("etiqueta") + "_serie.csv"));
        }
    }

    private static IngestaAMIPrx conectar(Communicator communicator, String endpoint) throws InterruptedException {
        long limite = System.currentTimeMillis() + 30_000;
        while (true) {
            try {
                IngestaAMIPrx proxy = IngestaAMIPrx.checkedCast(communicator.stringToProxy(endpoint));
                if (proxy != null) {
                    return proxy.ice_connectionCached(false);
                }
                throw new IllegalStateException("El objeto remoto no implementa IngestaAMI: " + endpoint);
            } catch (com.zeroc.Ice.LocalException e) {
                if (System.currentTimeMillis() > limite) {
                    throw e;
                }
                System.out.println("Esperando la ingesta en " + endpoint + " ...");
                Thread.sleep(2000);
            }
        }
    }

    private static int pendientes(List<ConcentradorSimulado> concentradores) {
        int total = 0;
        for (ConcentradorSimulado c : concentradores) {
            total += c.pendientes();
        }
        return total;
    }
}
