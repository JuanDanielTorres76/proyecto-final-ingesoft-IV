package co.edu.icesi.smartgrid.cod;

public record EstadoTransformador(String id, String circuito, double lat, double lon, String estado, int evento,
                                  long emitidoEnMs, long actualizadoEnMs) {

    public EstadoTransformador con(CambioEstado c) {
        return new EstadoTransformador(id, circuito, lat, lon, c.estado(), c.evento(), c.emitidoEnMs(), c.actualizadoEnMs());
    }
}
