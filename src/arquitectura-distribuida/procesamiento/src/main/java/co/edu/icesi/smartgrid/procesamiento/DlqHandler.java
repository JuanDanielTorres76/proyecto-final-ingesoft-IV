package co.edu.icesi.smartgrid.procesamiento;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.LongAdder;

public final class DlqHandler {

    public static final String TOPICO_DLQ = "telemetria.DLQ";

    private final KafkaProducer<String, String> productor;
    private final LongAdder enviados = new LongAdder();

    public DlqHandler(KafkaProducer<String, String> productor) {
        this.productor = productor;
    }

    public void enviar(ConsumerRecord<String, String> registro, Exception causa) {
        ProducerRecord<String, String> r = new ProducerRecord<>(TOPICO_DLQ, registro.key(), registro.value());
        r.headers().add("topico-origen", registro.topic().getBytes(StandardCharsets.UTF_8));
        r.headers().add("particion", Integer.toString(registro.partition()).getBytes(StandardCharsets.UTF_8));
        r.headers().add("offset", Long.toString(registro.offset()).getBytes(StandardCharsets.UTF_8));
        r.headers().add("error", String.valueOf(causa.getMessage()).getBytes(StandardCharsets.UTF_8));
        productor.send(r);
        enviados.increment();
    }

    public long enviados() {
        return enviados.sum();
    }
}
