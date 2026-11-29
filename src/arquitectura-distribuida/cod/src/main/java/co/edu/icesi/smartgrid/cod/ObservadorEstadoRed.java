package co.edu.icesi.smartgrid.cod;

import java.util.Set;

public interface ObservadorEstadoRed {

    void actualizar(CambioEstado cambio);

    String operador();

    Set<String> zonas();
}
