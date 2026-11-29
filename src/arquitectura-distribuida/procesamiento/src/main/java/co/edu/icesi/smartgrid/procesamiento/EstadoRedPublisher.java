package co.edu.icesi.smartgrid.procesamiento;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;

public final class EstadoRedPublisher {

    public static final String TOPICO_ESTADO = "estado-red";

    private final KafkaProducer<String, String> productor;

    public EstadoRedPublisher(KafkaProducer<String, String> productor) {
        this.productor = productor;
    }

    public void publicar(CambioEstado cambio) {
        productor.send(new ProducerRecord<>(TOPICO_ESTADO, cambio.transformerId(), cambio.aTexto()));
    }
}
