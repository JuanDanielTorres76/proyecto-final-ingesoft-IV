package co.edu.icesi.smartgrid.simulador;

import co.edu.icesi.smartgrid.ami.Datagrama;
import co.edu.icesi.smartgrid.ami.IngestaAMIPrx;
import co.edu.icesi.smartgrid.ami.ResultadoIngesta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

public final class ConcentradorSimulado implements Runnable {

    private static final long BACKOFF_MIN_MS = 200;
    private static final long BACKOFF_MAX_MS = 5000;
    private static final int MAX_EMISIONES_POR_CICLO = 50;

    private final String transformerId;
    private final List<DispositivoSimulado> dispositivos;
    private final IngestaAMIPrx ingesta;
    private final ControlEscenario escenario;
    private final ControlFallas fallas;
    private final Metricas metricas;
    private final BufferStoreForward buffer;
    private final int tamanoLote;
    private final SplittableRandom aleatorio;
    private final Map<String, Long> lastGaspProgramado = new HashMap<>();
    private final Set<String> enCorte = new HashSet<>();
    private long backoffMs = BACKOFF_MIN_MS;
    private long proximoReintentoMs;

    public ConcentradorSimulado(String transformerId, List<DispositivoSimulado> dispositivos, IngestaAMIPrx ingesta,
                                ControlEscenario escenario, ControlFallas fallas, Metricas metricas,
                                BufferStoreForward buffer, int tamanoLote, long semilla) {
        this.transformerId = transformerId;
        this.dispositivos = dispositivos;
        this.ingesta = ingesta;
        this.escenario = escenario;
        this.fallas = fallas;
        this.metricas = metricas;
        this.buffer = buffer;
        this.tamanoLote = tamanoLote;
        this.aleatorio = new SplittableRandom(semilla ^ transformerId.hashCode());
        long periodo = escenario.periodoMs(escenario.inicioMs());
        for (DispositivoSimulado d : dispositivos) {
            d.programar(escenario.inicioMs() + aleatorio.nextLong(Math.max(1, periodo)));
        }
    }

    @Override
    public void run() {
        try {
            long ahora = System.currentTimeMillis();
            if (escenario.generacionActiva(ahora)) {
                List<Datagrama> nuevos = generar(ahora);
                if (!nuevos.isEmpty()) {
                    metricas.generado(ahora, nuevos.size(), contarCriticos(nuevos), escenario.tasaObjetivo(ahora));
                    encolar(nuevos, ahora);
                }
            }
            if (buffer != null) {
                enviarPendientes(ahora);
            }
        } catch (RuntimeException e) {
            System.err.println("[" + transformerId + "] " + e);
        }
    }

    private List<Datagrama> generar(long ahora) {
        List<Datagrama> nuevos = new ArrayList<>();
        long periodo = escenario.periodoMs(ahora);
        for (DispositivoSimulado d : dispositivos) {
            boolean caido = escenario.circuitoCaido(d.circuitId(), ahora);
            if (caido) {
                if (!enCorte.contains(d.id())) {
                    long programado = lastGaspProgramado.computeIfAbsent(d.id(),
                            k -> escenario.inicioCorteMs() + aleatorio.nextLong(5000));
                    if (ahora >= programado) {
                        nuevos.add(d.emitir(ahora, periodo, DispositivoSimulado.EV_LAST_GASP));
                        enCorte.add(d.id());
                    }
                }
                continue;
            }
            if (enCorte.remove(d.id())) {
                lastGaspProgramado.remove(d.id());
                nuevos.add(d.emitir(ahora, periodo, DispositivoSimulado.EV_RESTABLECIDO));
                d.programar(ahora + periodo);
                continue;
            }
            int emitidos = 0;
            while (ahora >= d.proximaEmisionMs() && emitidos < MAX_EMISIONES_POR_CICLO) {
                nuevos.add(d.emitir(ahora, periodo, DispositivoSimulado.EV_NORMAL));
                d.programar(d.proximaEmisionMs() + periodo);
                emitidos++;
            }
            if (ahora >= d.proximaEmisionMs()) {
                d.programar(ahora + periodo);
            }
        }
        return nuevos;
    }

    private void encolar(List<Datagrama> nuevos, long ahora) {
        for (int i = 0; i < nuevos.size(); i += tamanoLote) {
            Datagrama[] lote = nuevos.subList(i, Math.min(nuevos.size(), i + tamanoLote)).toArray(new Datagrama[0]);
            if (buffer != null) {
                buffer.guardar(lote);
            } else {
                enviarSinGarantia(lote, ahora);
            }
        }
    }

    private void enviarSinGarantia(Datagrama[] lote, long ahora) {
        int criticos = contarCriticos(List.of(lote));
        if (!fallas.redDisponible(ahora)) {
            metricas.perdido(ahora, lote.length, criticos);
            return;
        }
        try {
            long t0 = System.nanoTime();
            ResultadoIngesta r = ingesta.enviarLote(lote);
            metricas.confirmado(System.currentTimeMillis(), r.aceptados, r.rechazados, criticos, (System.nanoTime() - t0) / 1_000_000);
        } catch (com.zeroc.Ice.LocalException e) {
            metricas.perdido(System.currentTimeMillis(), lote.length, criticos);
        }
    }

    private void enviarPendientes(long ahora) {
        if (ahora < proximoReintentoMs) {
            return;
        }
        while (!buffer.vacio()) {
            Map.Entry<Long, Datagrama[]> pendiente = buffer.masAntiguo();
            Datagrama[] lote = pendiente.getValue();
            if (!fallas.redDisponible(System.currentTimeMillis())) {
                programarReintento();
                return;
            }
            try {
                long t0 = System.nanoTime();
                ResultadoIngesta r = ingesta.enviarLote(lote);
                metricas.confirmado(System.currentTimeMillis(), r.aceptados, r.rechazados,
                        contarCriticos(List.of(lote)), (System.nanoTime() - t0) / 1_000_000);
                buffer.confirmar(pendiente.getKey());
                backoffMs = BACKOFF_MIN_MS;
            } catch (com.zeroc.Ice.LocalException e) {
                programarReintento();
                return;
            }
        }
    }

    private void programarReintento() {
        long ahora = System.currentTimeMillis();
        metricas.reintento(ahora);
        proximoReintentoMs = ahora + backoffMs;
        backoffMs = Math.min(BACKOFF_MAX_MS, backoffMs * 2);
    }

    private static int contarCriticos(List<Datagrama> datagramas) {
        int c = 0;
        for (Datagrama d : datagramas) {
            if (d.eventCode == DispositivoSimulado.EV_LAST_GASP || d.eventCode == DispositivoSimulado.EV_TAMPER) {
                c++;
            }
        }
        return c;
    }

    public int pendientes() {
        return buffer == null ? 0 : buffer.datagramasPendientes();
    }
}
