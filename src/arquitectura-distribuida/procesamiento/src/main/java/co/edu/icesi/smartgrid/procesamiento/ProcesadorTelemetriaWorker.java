package co.edu.icesi.smartgrid.procesamiento;

import co.edu.icesi.smartgrid.comun.Json;
import co.edu.icesi.smartgrid.comun.PoolConexiones;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.errors.WakeupException;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.LongAdder;

public final class ProcesadorTelemetriaWorker implements Runnable {

    public static final String TOPICO_TELEMETRIA = "telemetria";
    public static final String TOPICO_REPORTES = "reportes-campo";
    private static final int REINTENTOS = 3;

    private final KafkaConsumer<String, String> consumidor;
    private final KafkaProducer<String, String> productor;
    private final PoolConexiones bd;
    private final NormalizadorDatagramas normalizador = new NormalizadorDatagramas();
    private final ClasificadorEventos clasificador;
    private final RepositorioLecturas repositorio = new RepositorioLecturas();
    private final GestorAlarmas alarmas;
    private final AgregadorEstadoRed agregador;
    private final EstadoRedPublisher estadoRed;
    private final DlqHandler dlq;
    private final String nombre;
    private final LongAdder procesados = new LongAdder();
    private final LongAdder cambios = new LongAdder();
    private volatile boolean activo = true;

    public ProcesadorTelemetriaWorker(String kafka, PoolConexiones bd) throws IOException, SQLException {
        this.nombre = "worker-" + UUID.randomUUID().toString().substring(0, 6);
        Properties pc = cargar("/consumer.properties");
        pc.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka);
        pc.put(ConsumerConfig.CLIENT_ID_CONFIG, nombre);
        Properties pp = cargar("/producer.properties");
        pp.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka);
        this.consumidor = new KafkaConsumer<>(pc);
        this.productor = new KafkaProducer<>(pp);
        this.bd = bd;
        this.clasificador = new ClasificadorEventos(bd);
        this.alarmas = new GestorAlarmas(clasificador, productor);
        this.agregador = new AgregadorEstadoRed(bd);
        this.estadoRed = new EstadoRedPublisher(productor);
        this.dlq = new DlqHandler(productor);
    }

    private static Properties cargar(String recurso) throws IOException {
        Properties p = new Properties();
        try (InputStream in = ProcesadorTelemetriaWorker.class.getResourceAsStream(recurso)) {
            p.load(in);
        }
        return p;
    }

    @Override
    public void run() {
        try {
            consumidor.subscribe(List.of(TOPICO_TELEMETRIA, TOPICO_REPORTES));
            while (activo) {
                ConsumerRecords<String, String> registros = consumidor.poll(Duration.ofMillis(500));
                if (registros.isEmpty()) {
                    continue;
                }
                procesar(registros);
                productor.flush();
                consumidor.commitSync();
            }
        } catch (WakeupException e) {
            if (activo) {
                throw e;
            }
        } finally {
            consumidor.close();
            productor.close();
        }
    }

    private void procesar(ConsumerRecords<String, String> registros) {
        List<Lectura> lecturas = new ArrayList<>();
        List<ConsumerRecord<String, String>> origen = new ArrayList<>();
        List<ConsumerRecord<String, String>> reportes = new ArrayList<>();
        for (ConsumerRecord<String, String> r : registros) {
            if (TOPICO_REPORTES.equals(r.topic())) {
                reportes.add(r);
                continue;
            }
            try {
                lecturas.add(normalizador.normalizar(r.value()));
                origen.add(r);
            } catch (RuntimeException e) {
                dlq.enviar(r, e);
            }
        }
        List<Lectura> conAlarma = persistirConReintentos(lecturas, origen);
        alarmas.publicar(conAlarma);
        for (Lectura l : lecturas) {
            Optional<CambioEstado> cambio = agregador.aplicar(l, clasificador.clasificar(l.eventCode()));
            cambio.ifPresent(c -> {
                estadoRed.publicar(c);
                cambios.increment();
            });
        }
        for (ConsumerRecord<String, String> r : reportes) {
            procesarReporte(r);
        }
        procesados.add(lecturas.size() + reportes.size());
    }

    private List<Lectura> persistirConReintentos(List<Lectura> lecturas, List<ConsumerRecord<String, String>> origen) {
        if (lecturas.isEmpty()) {
            return List.of();
        }
        SQLException ultimo = null;
        for (int intento = 1; intento <= REINTENTOS; intento++) {
            Connection c = null;
            try {
                c = bd.tomar();
                c.setAutoCommit(false);
                repositorio.guardar(c, lecturas);
                List<Lectura> conAlarma = alarmas.registrar(c, lecturas);
                c.commit();
                return conAlarma;
            } catch (SQLException e) {
                ultimo = e;
                if (c != null) {
                    try {
                        c.rollback();
                    } catch (SQLException ignorada) {
                        System.err.println(ignorada.getMessage());
                    }
                }
                try {
                    Thread.sleep(200L * intento);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            } finally {
                if (c != null) {
                    try {
                        c.setAutoCommit(true);
                    } catch (SQLException ignorada) {
                        System.err.println(ignorada.getMessage());
                    }
                    bd.devolver(c);
                }
            }
        }
        for (ConsumerRecord<String, String> r : origen) {
            dlq.enviar(r, ultimo);
        }
        lecturas.clear();
        return List.of();
    }

    private void procesarReporte(ConsumerRecord<String, String> r) {
        try {
            String trafo = Json.campo(r.value(), "transformerId");
            String terminal = Json.campo(r.value(), "terminalId");
            int evento = Integer.parseInt(Json.campo(r.value(), "eventCode"));
            long emitido = Long.parseLong(Optional.ofNullable(Json.campo(r.value(), "emitidoEnMs")).orElse(Long.toString(r.timestamp())));
            Timestamp ts = new Timestamp(System.currentTimeMillis());
            Connection c = bd.tomar();
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO reportes_campo (terminal_id, transformer_id, ts, event_code, descripcion) VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, terminal);
                ps.setString(2, trafo);
                ps.setTimestamp(3, ts);
                ps.setInt(4, evento);
                ps.setString(5, Json.campo(r.value(), "descripcion"));
                ps.executeUpdate();
                Lectura l = new Lectura(terminal, trafo, ts, 0, 0, 0, evento, emitido);
                List<Lectura> conAlarma = alarmas.registrar(c, List.of(l));
                alarmas.publicar(conAlarma);
                agregador.aplicar(l, clasificador.clasificar(evento)).ifPresent(estadoRed::publicar);
            } finally {
                bd.devolver(c);
            }
        } catch (RuntimeException | SQLException e) {
            dlq.enviar(r, e);
        }
    }

    public void detener() {
        activo = false;
        consumidor.wakeup();
    }

    public String resumen() {
        return String.format("[%s] procesados=%d cambios_estado=%d dlq=%d", nombre, procesados.sum(), cambios.sum(), dlq.enviados());
    }

    public static void main(String[] args) throws Exception {
        String kafka = System.getenv().getOrDefault("KAFKA_BOOTSTRAP", "localhost:29092,localhost:29093,localhost:29094");
        String jdbc = System.getenv().getOrDefault("JDBC_URL", "jdbc:postgresql://localhost:5434/smartgrid");
        for (int i = 0; i + 1 < args.length; i += 2) {
            if ("--kafka".equals(args[i])) {
                kafka = args[i + 1];
            } else if ("--jdbc".equals(args[i])) {
                jdbc = args[i + 1];
            }
        }
        PoolConexiones bd = new PoolConexiones(jdbc, "smartgrid", "smartgrid", 2);
        ProcesadorTelemetriaWorker worker = new ProcesadorTelemetriaWorker(kafka, bd);
        Runtime.getRuntime().addShutdownHook(new Thread(worker::detener));
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor().scheduleAtFixedRate(() ->
                System.out.println(worker.resumen()), 10, 10, java.util.concurrent.TimeUnit.SECONDS);
        System.out.printf("Worker de procesamiento %s en el consumer group 'procesamiento' (Kafka %s, BD %s)%n", worker.nombre, kafka, jdbc);
        worker.run();
        bd.close();
    }
}
