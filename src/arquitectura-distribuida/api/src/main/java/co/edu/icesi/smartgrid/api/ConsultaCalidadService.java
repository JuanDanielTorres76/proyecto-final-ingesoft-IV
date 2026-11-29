package co.edu.icesi.smartgrid.api;

import java.util.List;
import java.util.Map;

public interface ConsultaCalidadService {

    Map<String, Object> indicesCalidad(String circuitId, int anio);

    List<Map<String, Object>> historialConsumo(String meterId, int anio);
}
