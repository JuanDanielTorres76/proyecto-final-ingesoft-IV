package co.edu.icesi.smartgrid.cod;

import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.Map;
import java.util.Set;

public final class SesionOperadorObserver implements ObservadorEstadoRed {

    private final String operador;
    private volatile Set<String> zonas;
    private final SimpMessagingTemplate canal;

    public SesionOperadorObserver(String operador, Set<String> zonas, SimpMessagingTemplate canal) {
        this.operador = operador;
        this.zonas = zonas;
        this.canal = canal;
    }

    @Override
    public void actualizar(CambioEstado c) {
        canal.convertAndSend("/topic/operador/" + operador, Map.of(
                "id", c.transformerId(), "circuito", c.circuitId(), "estado", c.estado(), "evento", c.evento(),
                "emitidoEnMs", c.emitidoEnMs(), "actualizadoEnMs", c.actualizadoEnMs(), "enviadoEnMs", System.currentTimeMillis()));
    }

    @Override
    public String operador() {
        return operador;
    }

    @Override
    public Set<String> zonas() {
        return zonas;
    }

    public void cambiarZonas(Set<String> nuevas) {
        this.zonas = nuevas;
    }
}
