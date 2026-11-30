package co.edu.icesi.smartgrid.ingesta;

import co.edu.icesi.smartgrid.ami.Datagrama;
import co.edu.icesi.smartgrid.comun.DatagramaCodec;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.concurrent.Future;

public final class KafkaPublisher implements AutoCloseable {

    public static final String TOPICO_TELEMETRIA = "telemetria";

    private final KafkaProducer<String, String> productor;

    public KafkaPublisher(String servidores) throws IOException {
        Properties props = new Properties();
        try (InputStream in = KafkaPublisher.class.getResourceAsStream("/producer.properties")) {
            props.load(in);
        }
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, servidores);
        String acks = System.getenv("KAFKA_ACKS");
        if (acks != null && !acks.isBlank()) {
            props.put("acks", acks);
            props.put("enable.idempotence", Boolean.toString("all".equals(acks)));
        }
        props.put(ProducerConfig.CLIENT_ID_CONFIG, "ingesta-" + java.util.UUID.randomUUID().toString().substring(0, 8));
        this.productor = new KafkaProducer<>(props);
    }

    public Future<RecordMetadata> publicar(Datagrama d) {
        return productor.send(new ProducerRecord<>(TOPICO_TELEMETRIA, d.transformerId, DatagramaCodec.aTexto(d)));
    }

    @Override
    public void close() {
        productor.close();
    }
}
