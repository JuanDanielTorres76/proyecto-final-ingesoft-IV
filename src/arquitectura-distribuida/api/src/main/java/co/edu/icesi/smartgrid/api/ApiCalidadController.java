package co.edu.icesi.smartgrid.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/v1")
public class ApiCalidadController {

    private final ConsultaCalidadService servicio;
    private final ConsultaCalidadCache cache;

    public ApiCalidadController(ConsultaCalidadService servicio, ConsultaCalidadCache cache) {
        this.servicio = servicio;
        this.cache = cache;
    }

    @GetMapping("/estado")
    public Map<String, Object> estado() {
        return Map.of("servicio", "api-calidad", "version", "v1", "rechazadas", AuditoriaFilter.rechazadas(),
                "cacheAciertos", cache.aciertos(), "cacheFallos", cache.fallos());
    }

    @GetMapping("/calidad/{circuito}")
    public ResponseEntity<Map<String, Object>> calidad(@PathVariable String circuito, @RequestParam(defaultValue = "2025") int anio) {
        Map<String, Object> r = servicio.indicesCalidad(circuito, anio);
        return r.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok(r);
    }

    @GetMapping("/consumo/{medidor}")
    public List<Map<String, Object>> consumo(@PathVariable String medidor, @RequestParam(defaultValue = "2025") int anio) {
        return servicio.historialConsumo(medidor, anio);
    }
}
