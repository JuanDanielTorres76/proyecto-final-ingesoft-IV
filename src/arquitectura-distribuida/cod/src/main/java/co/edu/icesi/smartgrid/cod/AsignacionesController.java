package co.edu.icesi.smartgrid.cod;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api")
public class AsignacionesController {

    private final AsignacionesService asignaciones;
    private final EstadoRedNotifier notificador;

    public AsignacionesController(AsignacionesService asignaciones, EstadoRedNotifier notificador) {
        this.asignaciones = asignaciones;
        this.notificador = notificador;
    }

    @GetMapping("/operadores")
    public List<String> operadores() {
        return asignaciones.operadores();
    }

    @GetMapping("/asignaciones/{operador}")
    public Set<String> zonas(@PathVariable String operador) {
        return asignaciones.zonasDe(operador);
    }

    @PutMapping("/asignaciones/{operador}")
    public Set<String> asignar(@PathVariable String operador, @RequestBody List<String> circuitos) {
        asignaciones.asignar(operador, circuitos);
        notificador.refrescarZonas(operador);
        return asignaciones.zonasDe(operador);
    }
}
