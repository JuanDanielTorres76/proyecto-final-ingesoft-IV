package co.edu.icesi.smartgrid.cod;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api")
public class MapaController {

    private final EstadoRedService estadoRed;
    private final AsignacionesService asignaciones;
    private final EstadoRedNotifier notificador;
    private final LatenciaRecorder latencias;

    public MapaController(EstadoRedService estadoRed, AsignacionesService asignaciones, EstadoRedNotifier notificador, LatenciaRecorder latencias) {
        this.estadoRed = estadoRed;
        this.asignaciones = asignaciones;
        this.notificador = notificador;
        this.latencias = latencias;
    }

    @GetMapping("/estado")
    public Map<String, Object> estado(@RequestParam(defaultValue = AsignacionesService.TODOS) String operador) {
        Set<String> zonas = asignaciones.zonasDe(operador);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("operador", operador);
        r.put("zonas", zonas);
        r.put("generadoEnMs", System.currentTimeMillis());
        r.put("transformadores", estadoRed.estado(zonas));
        r.put("circuitos", estadoRed.circuitos(zonas));
        return r;
    }

    @GetMapping("/metricas/latencia")
    public Map<String, Object> latencia() {
        Map<String, Object> r = new LinkedHashMap<>(latencias.resumen());
        r.put("observadores", notificador.observadores());
        return r;
    }

    @PostMapping("/metricas/latencia/reiniciar")
    public Map<String, Object> reiniciar() {
        latencias.reiniciar();
        return latencias.resumen();
    }
}
