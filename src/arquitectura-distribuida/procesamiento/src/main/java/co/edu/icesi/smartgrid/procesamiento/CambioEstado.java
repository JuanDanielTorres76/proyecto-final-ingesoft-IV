package co.edu.icesi.smartgrid.procesamiento;

public record CambioEstado(String transformerId, String circuitId, String estado, int evento, long emitidoEnMs, long actualizadoEnMs) {

    public String aTexto() {
        return transformerId + ";" + circuitId + ";" + estado + ";" + evento + ";" + emitidoEnMs + ";" + actualizadoEnMs;
    }
}
