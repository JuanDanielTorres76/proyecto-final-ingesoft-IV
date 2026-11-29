package co.edu.icesi.smartgrid.simulador;

public final class ControlFallas {

    private final long inicioFallaMs;
    private final long finFallaMs;

    public ControlFallas(String especificacion, long inicioMs) {
        if (especificacion == null || especificacion.isBlank()) {
            inicioFallaMs = Long.MAX_VALUE;
            finFallaMs = Long.MAX_VALUE;
        } else {
            String[] partes = especificacion.split(":");
            inicioFallaMs = inicioMs + Long.parseLong(partes[0].trim()) * 1000;
            finFallaMs = inicioFallaMs + Long.parseLong(partes[1].trim()) * 1000;
        }
    }

    public boolean redDisponible(long ahoraMs) {
        return ahoraMs < inicioFallaMs || ahoraMs >= finFallaMs;
    }
}
