package co.edu.icesi.smartgrid.cod;

import jakarta.annotation.PostConstruct;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class EstadoRedService {

    public record Circuito(String id, String nombre) {
    }

    private final JdbcTemplate jdbc;
    private final Map<String, EstadoTransformador> transformadores = new ConcurrentHashMap<>();
    private final Map<String, Circuito> circuitos = new LinkedHashMap<>();

    public EstadoRedService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    public void cargarTopologia() {
        jdbc.query("SELECT circuit_id, nombre FROM circuitos ORDER BY circuit_id",
                (r, i) -> circuitos.put(r.getString(1), new Circuito(r.getString(1), r.getString(2))));
        jdbc.query("SELECT transformer_id, circuit_id, latitud, longitud FROM transformadores",
                (r, i) -> transformadores.put(r.getString(1), new EstadoTransformador(r.getString(1), r.getString(2),
                        r.getDouble(3), r.getDouble(4), "normal", 0, 0, 0)));
    }

    public void aplicar(CambioEstado cambio) {
        transformadores.computeIfPresent(cambio.transformerId(), (k, actual) -> actual.con(cambio));
    }

    public List<EstadoTransformador> estado(Set<String> zonas) {
        List<EstadoTransformador> lista = new ArrayList<>();
        for (EstadoTransformador t : transformadores.values()) {
            if (zonas == null || zonas.contains(t.circuito())) {
                lista.add(t);
            }
        }
        lista.sort((a, b) -> a.id().compareTo(b.id()));
        return lista;
    }

    public List<Map<String, String>> circuitos(Set<String> zonas) {
        Map<String, String> peor = new LinkedHashMap<>();
        for (EstadoTransformador t : transformadores.values()) {
            peor.merge(t.circuito(), t.estado(), (a, b) -> rango(a) >= rango(b) ? a : b);
        }
        List<Map<String, String>> lista = new ArrayList<>();
        for (Circuito c : circuitos.values()) {
            if (zonas == null || zonas.contains(c.id())) {
                lista.add(Map.of("id", c.id(), "nombre", c.nombre(), "estado", peor.getOrDefault(c.id(), "normal")));
            }
        }
        return lista;
    }

    public Set<String> idsCircuitos() {
        return circuitos.keySet();
    }

    private static int rango(String estado) {
        return switch (estado) {
            case "corte" -> 3;
            case "fraude" -> 2;
            case "advertencia" -> 1;
            default -> 0;
        };
    }
}
