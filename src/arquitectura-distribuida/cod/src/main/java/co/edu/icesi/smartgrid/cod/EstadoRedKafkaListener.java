package co.edu.icesi.smartgrid.cod;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class EstadoRedKafkaListener {

    private final EstadoRedService estadoRed;
    private final EstadoRedNotifier notificador;

    public EstadoRedKafkaListener(EstadoRedService estadoRed, EstadoRedNotifier notificador) {
        this.estadoRed = estadoRed;
        this.notificador = notificador;
    }

    @KafkaListener(topics = "estado-red", groupId = "cod-${random.uuid}")
    public void recibir(String valor) {
        CambioEstado cambio = CambioEstado.desdeTexto(valor);
        estadoRed.aplicar(cambio);
        notificador.notifyObservers(cambio);
    }
}
