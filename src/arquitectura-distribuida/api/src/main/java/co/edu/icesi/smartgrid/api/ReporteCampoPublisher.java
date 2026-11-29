package co.edu.icesi.smartgrid.api;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class ReporteCampoPublisher {

    public static final String TOPICO = "reportes-campo";

    private final KafkaTemplate<String, String> kafka;

    public ReporteCampoPublisher(KafkaTemplate<String, String> kafka) {
        this.kafka = kafka;
    }

    public void publicar(String transformerId, String json) {
        kafka.send(TOPICO, transformerId, json);
    }
}
