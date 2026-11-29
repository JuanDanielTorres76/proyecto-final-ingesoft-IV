package co.edu.icesi.smartgrid.cod;

public record CambioEstado(String transformerId, String circuitId, String estado, int evento, long emitidoEnMs, long actualizadoEnMs) {

    public static CambioEstado desdeTexto(String texto) {
        String[] f = texto.split(";", -1);
        return new CambioEstado(f[0], f[1], f[2], Integer.parseInt(f[3]), Long.parseLong(f[4]), Long.parseLong(f[5]));
    }
}
