package co.edu.icesi.smartgrid.simulador;

import java.util.List;

public final class ControlEscenario {

    public enum Tipo { NORMAL, LAST_GASP, RAMPA, FALLA_RED }

    private final Tipo tipo;
    private final long inicioMs;
    private final int totalMedidores;
    private final long periodoBaseMs;
    private final long duracionMs;
    private final List<Integer> rampa;
    private final long duracionEtapaMs;
    private final String circuitoCorte;
    private final long inicioCorteMs;
    private final long finCorteMs;
    private volatile boolean generacionActiva = true;

    public ControlEscenario(Configuracion c, int totalMedidores, long inicioMs) {
        this.tipo = Tipo.valueOf(c.texto("escenario").toUpperCase().replace('-', '_'));
        this.inicioMs = inicioMs;
        this.totalMedidores = totalMedidores;
        this.periodoBaseMs = c.largo("periodo") * 1000;
        this.rampa = c.listaEnteros("rampa");
        this.duracionEtapaMs = c.largo("duracion-etapa") * 1000;
        this.duracionMs = tipo == Tipo.RAMPA ? rampa.size() * duracionEtapaMs : c.largo("duracion") * 1000;
        this.circuitoCorte = c.texto("circuito-corte");
        this.inicioCorteMs = inicioMs + c.largo("inicio-corte") * 1000;
        this.finCorteMs = inicioCorteMs + c.largo("duracion-corte") * 1000;
    }

    public long periodoMs(long ahoraMs) {
        if (tipo != Tipo.RAMPA) {
            return periodoBaseMs;
        }
        int tasa = tasaObjetivo(ahoraMs);
        return Math.max(1, (long) totalMedidores * 1000L / Math.max(1, tasa));
    }

    public int tasaObjetivo(long ahoraMs) {
        if (tipo == Tipo.RAMPA) {
            int etapa = (int) Math.min(rampa.size() - 1, Math.max(0, (ahoraMs - inicioMs) / duracionEtapaMs));
            return rampa.get(etapa);
        }
        return (int) (totalMedidores * 1000L / periodoBaseMs);
    }

    public boolean circuitoCaido(String circuitId, long ahoraMs) {
        return tipo == Tipo.LAST_GASP && circuitoCorte.equals(circuitId) && ahoraMs >= inicioCorteMs && ahoraMs < finCorteMs;
    }

    public long inicioCorteMs() {
        return inicioCorteMs;
    }

    public boolean generacionActiva(long ahoraMs) {
        return generacionActiva && ahoraMs - inicioMs < duracionMs;
    }

    public void detenerGeneracion() {
        generacionActiva = false;
    }

    public long duracionMs() {
        return duracionMs;
    }

    public long inicioMs() {
        return inicioMs;
    }

    public Tipo tipo() {
        return tipo;
    }
}
