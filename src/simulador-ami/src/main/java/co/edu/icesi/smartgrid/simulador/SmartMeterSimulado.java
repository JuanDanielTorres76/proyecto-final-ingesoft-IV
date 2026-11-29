package co.edu.icesi.smartgrid.simulador;

import co.edu.icesi.smartgrid.ami.Datagrama;

import java.time.LocalTime;

public final class SmartMeterSimulado extends DispositivoSimulado {

    private static final double[] BASE_RESIDENCIAL_KW = {0.15, 0.15, 0.19, 0.23, 0.29, 0.375, 0.52};

    private final double baseKw;
    private final double voltajeNominal;

    public SmartMeterSimulado(Topologia.Medidor medidor, long semilla) {
        super(medidor.id(), medidor.transformerId(), medidor.circuitId(), semilla);
        double base = switch (medidor.tipoCliente()) {
            case "comercial" -> 0.75 + aleatorio.nextDouble() * 1.1;
            case "industrial" -> 5 + aleatorio.nextDouble() * 8.3;
            default -> BASE_RESIDENCIAL_KW[Math.max(0, Math.min(6, medidor.estrato()))];
        };
        this.baseKw = base * Math.exp(aleatorio.nextGaussian() * 0.25);
        this.voltajeNominal = "industrial".equals(medidor.tipoCliente()) ? 220 : 120;
    }

    @Override
    public Datagrama emitir(long ahoraMs, long periodoMs, int eventoForzado) {
        if (eventoForzado == EV_LAST_GASP) {
            return construir(ahoraMs, voltajeNominal * aleatorio.nextDouble() * 0.15, 0, periodoMs, EV_LAST_GASP);
        }
        double potencia = baseKw * perfilHorario(LocalTime.now().getHour()) * Math.exp(aleatorio.nextGaussian() * 0.15);
        double voltaje = voltajeNominal * (1 + aleatorio.nextGaussian() * 0.012);
        int evento = eventoForzado;
        if (evento == EV_NORMAL) {
            double r = aleatorio.nextDouble();
            if (r < 0.0005) {
                evento = EV_CAIDA_TENSION;
                voltaje = voltajeNominal * (0.82 + aleatorio.nextDouble() * 0.08);
            } else if (r < 0.0006) {
                evento = EV_TAMPER;
            }
        }
        return construir(ahoraMs, voltaje, potencia, periodoMs, evento);
    }
}
