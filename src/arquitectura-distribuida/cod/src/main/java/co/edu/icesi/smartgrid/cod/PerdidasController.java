package co.edu.icesi.smartgrid.cod;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class PerdidasController {

    private final ConsolaPerdidasService consola;

    public PerdidasController(ConsolaPerdidasService consola) {
        this.consola = consola;
    }

    @GetMapping("/perdidas")
    public List<Map<String, Object>> perdidas(@RequestParam(defaultValue = "2025") int anio) {
        return consola.perdidas(anio);
    }

    @GetMapping("/sospechosos")
    public List<Map<String, Object>> sospechosos(@RequestParam(defaultValue = "2025") int anio) {
        return consola.sospechosos(anio);
    }

    @PostMapping("/cierre")
    public Map<String, Object> cierre(@RequestParam(defaultValue = "2025") int anio) {
        return consola.cierre(anio);
    }
}
