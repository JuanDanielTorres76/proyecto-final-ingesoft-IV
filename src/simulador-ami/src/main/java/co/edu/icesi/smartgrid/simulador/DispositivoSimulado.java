package co.edu.icesi.smartgrid.simulador;

import co.edu.icesi.smartgrid.ami.Datagrama;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.SplittableRandom;

public abstract class DispositivoSimulado {

    public static final int EV_NORMAL = 0;
    public static final int EV_SOBRECARGA = 1;
    public static final int EV_CAIDA_TENSION = 2;
    public static final int EV_LAST_GASP = 3;
    public static final int EV_TAMPER = 4;
    public static final int EV_RESTABLECIDO = 5;

    protected static final DateTimeFormatter FORMATO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    protected final String id;
    protected final String transformerId;
    protected final String circuitId;
    protected final SplittableRandom aleatorio;
    protected double acumuladoKwh;
    protected long proximaEmisionMs;
    protected double ultimaPotenciaKw;

    protected DispositivoSimulado(String id, String transformerId, String circuitId, long semilla) {
        this.id = id;
        this.transformerId = transformerId;
        this.circuitId = circuitId;
        this.aleatorio = new SplittableRandom(semilla ^ id.hashCode());
        this.acumuladoKwh = 800 + aleatorio.nextDouble() * 24000;
    }

    public abstract Datagrama emitir(long ahoraMs, long periodoMs, int eventoForzado);

    protected Datagrama construir(long ahoraMs, double voltaje, double potenciaKw, long periodoMs, int evento) {
        acumuladoKwh += potenciaKw * periodoMs / 3_600_000.0;
        ultimaPotenciaKw = potenciaKw;
        String ts = LocalDateTime.now().format(FORMATO);
        return new Datagrama(id, transformerId, ts, redondear(voltaje, 2), redondear(potenciaKw, 3),
                redondear(acumuladoKwh, 3), evento, ahoraMs);
    }

    protected static double redondear(double valor, int decimales) {
        double f = Math.pow(10, decimales);
        return Math.round(valor * f) / f;
    }

    protected static double perfilHorario(int hora) {
        double[] perfil = {0.55, 0.5, 0.48, 0.47, 0.5, 0.65, 0.95, 1.1, 1.0, 0.95, 0.95, 1.0,
                1.05, 1.0, 0.95, 0.95, 1.0, 1.15, 1.45, 1.6, 1.5, 1.25, 0.95, 0.7};
        return perfil[hora];
    }

    public String id() {
        return id;
    }

    public String transformerId() {
        return transformerId;
    }

    public String circuitId() {
        return circuitId;
    }

    public long proximaEmisionMs() {
        return proximaEmisionMs;
    }

    public void programar(long instanteMs) {
        this.proximaEmisionMs = instanteMs;
    }

    public double ultimaPotenciaKw() {
        return ultimaPotenciaKw;
    }
}
