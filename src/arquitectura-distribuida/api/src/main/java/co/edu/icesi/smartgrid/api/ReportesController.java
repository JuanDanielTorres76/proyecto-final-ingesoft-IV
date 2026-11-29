package co.edu.icesi.smartgrid.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/v1")
public class ReportesController {

    private final ReporteCampoPublisher publicador;

    public ReportesController(ReporteCampoPublisher publicador) {
        this.publicador = publicador;
    }

    @PostMapping("/reportes")
    public ResponseEntity<Map<String, Object>> reportar(@RequestBody Map<String, Object> reporte) {
        Object trafo = reporte.get("transformerId");
        Object terminal = reporte.get("terminalId");
        Object evento = reporte.get("eventCode");
        if (trafo == null || terminal == null || evento == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "transformerId, terminalId y eventCode son obligatorios"));
        }
        String json = String.format("{\"terminalId\":\"%s\",\"transformerId\":\"%s\",\"eventCode\":%s,\"descripcion\":\"%s\",\"emitidoEnMs\":%d}",
                terminal, trafo, evento, String.valueOf(reporte.getOrDefault("descripcion", "")).replace("\"", "'"), System.currentTimeMillis());
        publicador.publicar(trafo.toString(), json);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("aceptado", true));
    }
}
