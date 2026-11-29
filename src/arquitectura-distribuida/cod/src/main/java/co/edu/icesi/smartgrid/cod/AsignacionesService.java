package co.edu.icesi.smartgrid.cod;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class AsignacionesService {

    public static final String TODOS = "todos";

    private final JdbcTemplate jdbc;
    private final EstadoRedService estadoRed;

    public AsignacionesService(JdbcTemplate jdbc, EstadoRedService estadoRed) {
        this.jdbc = jdbc;
        this.estadoRed = estadoRed;
    }

    public Set<String> zonasDe(String operador) {
        if (operador == null || operador.isBlank() || TODOS.equals(operador)) {
            return new HashSet<>(estadoRed.idsCircuitos());
        }
        return new HashSet<>(jdbc.queryForList("SELECT circuit_id FROM asignaciones WHERE operador_id = ? ORDER BY circuit_id", String.class, operador));
    }

    public List<String> operadores() {
        return jdbc.queryForList("SELECT DISTINCT operador_id FROM asignaciones ORDER BY operador_id", String.class);
    }

    @Transactional
    public void asignar(String operador, List<String> circuitos) {
        jdbc.update("DELETE FROM asignaciones WHERE operador_id = ?", operador);
        for (String c : circuitos) {
            jdbc.update("INSERT INTO asignaciones (operador_id, circuit_id) VALUES (?, ?)", operador, c);
        }
    }
}
