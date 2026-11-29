package co.edu.icesi.smartgrid.simulador;

import co.edu.icesi.smartgrid.ami.Datagrama;

import java.util.List;

public final class MacromedidorSimulado extends DispositivoSimulado {

    private final double capacidadKw;
    private final double perdidaTecnica;
    private List<SmartMeterSimulado> medidores = List.of();

    public MacromedidorSimulado(Topologia.Transformador trafo, long semilla) {
        super(trafo.macromedidorId(), trafo.id(), trafo.circuitId(), semilla);
        this.capacidadKw = trafo.capacidadKva() * 0.9;
        this.perdidaTecnica = 1.025 + aleatorio.nextDouble() * 0.025;
        this.acumuladoKwh = 100_000 + aleatorio.nextDouble() * 800_000;
    }

    public void asociar(List<SmartMeterSimulado> medidoresDelTrafo) {
        this.medidores = List.copyOf(medidoresDelTrafo);
    }

    @Override
    public Datagrama emitir(long ahoraMs, long periodoMs, int eventoForzado) {
        if (eventoForzado == EV_LAST_GASP) {
            return construir(ahoraMs, 13200 * aleatorio.nextDouble() * 0.1, 0, periodoMs, EV_LAST_GASP);
        }
        double suma = 0;
        for (SmartMeterSimulado m : medidores) {
            suma += m.ultimaPotenciaKw();
        }
        double potencia = suma * perdidaTecnica;
        int evento = eventoForzado != EV_NORMAL ? eventoForzado : (potencia > capacidadKw ? EV_SOBRECARGA : EV_NORMAL);
        return construir(ahoraMs, 13200 * (1 + aleatorio.nextGaussian() * 0.008), potencia, periodoMs, evento);
    }
}
