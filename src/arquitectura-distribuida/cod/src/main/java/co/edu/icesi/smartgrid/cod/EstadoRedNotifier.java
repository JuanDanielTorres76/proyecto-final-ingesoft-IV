package co.edu.icesi.smartgrid.cod;

import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;
import org.springframework.web.socket.messaging.SessionUnsubscribeEvent;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class EstadoRedNotifier {

    private static final String PREFIJO = "/topic/operador/";

    private final Map<String, SesionOperadorObserver> observadores = new ConcurrentHashMap<>();
    private final AsignacionesService asignaciones;
    private final SimpMessagingTemplate canal;
    private final LatenciaRecorder latencias;

    public EstadoRedNotifier(AsignacionesService asignaciones, SimpMessagingTemplate canal, LatenciaRecorder latencias) {
        this.asignaciones = asignaciones;
        this.canal = canal;
        this.latencias = latencias;
    }

    public void attach(String clave, SesionOperadorObserver observador) {
        observadores.put(clave, observador);
    }

    public void detach(String clave) {
        observadores.remove(clave);
    }

    public void notifyObservers(CambioEstado cambio) {
        Set<String> notificados = new HashSet<>();
        for (ObservadorEstadoRed o : observadores.values()) {
            if (o.zonas().contains(cambio.circuitId()) && notificados.add(o.operador())) {
                o.actualizar(cambio);
            }
        }
        if (!notificados.isEmpty()) {
            latencias.registrar(cambio.emitidoEnMs());
        }
    }

    public void refrescarZonas(String operador) {
        Set<String> zonas = asignaciones.zonasDe(operador);
        observadores.values().stream().filter(o -> o.operador().equals(operador)).forEach(o -> o.cambiarZonas(zonas));
    }

    public int observadores() {
        return observadores.size();
    }

    @EventListener
    public void alSuscribirse(SessionSubscribeEvent evento) {
        StompHeaderAccessor h = StompHeaderAccessor.wrap(evento.getMessage());
        String destino = h.getDestination();
        if (destino != null && destino.startsWith(PREFIJO)) {
            String operador = destino.substring(PREFIJO.length());
            attach(h.getSessionId() + "/" + h.getSubscriptionId(),
                    new SesionOperadorObserver(operador, asignaciones.zonasDe(operador), canal));
        }
    }

    @EventListener
    public void alCancelar(SessionUnsubscribeEvent evento) {
        StompHeaderAccessor h = StompHeaderAccessor.wrap(evento.getMessage());
        detach(h.getSessionId() + "/" + h.getSubscriptionId());
    }

    @EventListener
    public void alDesconectar(SessionDisconnectEvent evento) {
        String prefijo = evento.getSessionId() + "/";
        observadores.keySet().removeIf(k -> k.startsWith(prefijo));
    }
}
