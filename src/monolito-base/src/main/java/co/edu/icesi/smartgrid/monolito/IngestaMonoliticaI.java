package co.edu.icesi.smartgrid.monolito;

import co.edu.icesi.smartgrid.ami.Datagrama;
import co.edu.icesi.smartgrid.ami.IngestaAMI;
import co.edu.icesi.smartgrid.ami.ResultadoIngesta;
import com.zeroc.Ice.Current;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

public final class IngestaMonoliticaI implements IngestaAMI {

    private static final String INSERTAR_LECTURA = "INSERT INTO lecturas (meter_id, transformer_id, ts, voltage_rms, active_power, cumulative_kwh, event_code) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (meter_id, ts) DO NOTHING";
    private static final String INSERTAR_ALARMA = "INSERT INTO alarmas (transformer_id, meter_id, event_code, categoria, prioridad, ts) VALUES (?, ?, ?, ?, ?, ?)";

    private final BaseDatos bd;
    private final CatalogoEventos catalogo;
    private final EstadoRed estado;
    private final LongAdder recibidos = new LongAdder();
    private final LongAdder alarmas = new LongAdder();

    public IngestaMonoliticaI(BaseDatos bd, CatalogoEventos catalogo, EstadoRed estado) {
        this.bd = bd;
        this.catalogo = catalogo;
        this.estado = estado;
    }

    @Override
    public ResultadoIngesta enviarLote(Datagrama[] lote, Current current) {
        List<Datagrama> validos = new ArrayList<>(lote.length);
        List<Timestamp> marcas = new ArrayList<>(lote.length);
        int rechazados = 0;
        for (Datagrama d : lote) {
            Timestamp ts = normalizar(d);
            if (ts == null) {
                rechazados++;
            } else {
                validos.add(d);
                marcas.add(ts);
            }
        }
        if (!validos.isEmpty()) {
            persistir(validos, marcas);
            for (Datagrama d : validos) {
                estado.aplicar(d.transformerId, d.meterId, catalogo.clasificar(d.eventCode), d.emitidoEnMs);
            }
        }
        recibidos.add(validos.size());
        return new ResultadoIngesta(validos.size(), rechazados);
    }

    @Override
    public boolean enviarDatagrama(Datagrama datagrama, Current current) {
        return enviarLote(new Datagrama[]{datagrama}, current).aceptados == 1;
    }

    private Timestamp normalizar(Datagrama d) {
        if (d.meterId == null || d.meterId.isBlank() || !estado.existe(d.transformerId)
                || d.cumulativeKwh < 0 || d.voltageRms < 0 || d.activePower < 0) {
            return null;
        }
        try {
            return Timestamp.valueOf(d.timestamp);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void persistir(List<Datagrama> datagramas, List<Timestamp> marcas) {
        Connection c = null;
        try {
            c = bd.tomar();
            c.setAutoCommit(false);
            try (PreparedStatement lec = c.prepareStatement(INSERTAR_LECTURA);
                 PreparedStatement ala = c.prepareStatement(INSERTAR_ALARMA)) {
                int nAlarmas = 0;
                for (int i = 0; i < datagramas.size(); i++) {
                    Datagrama d = datagramas.get(i);
                    lec.setString(1, d.meterId);
                    lec.setString(2, d.transformerId);
                    lec.setTimestamp(3, marcas.get(i));
                    lec.setDouble(4, d.voltageRms);
                    lec.setDouble(5, d.activePower);
                    lec.setDouble(6, d.cumulativeKwh);
                    lec.setInt(7, d.eventCode);
                    lec.addBatch();
                    CatalogoEventos.Entrada e = catalogo.clasificar(d.eventCode);
                    if (e.generaAlarma()) {
                        ala.setString(1, d.transformerId);
                        ala.setString(2, d.meterId);
                        ala.setInt(3, d.eventCode);
                        ala.setString(4, e.categoria());
                        ala.setInt(5, e.prioridad());
                        ala.setTimestamp(6, marcas.get(i));
                        ala.addBatch();
                        nAlarmas++;
                    }
                }
                lec.executeBatch();
                if (nAlarmas > 0) {
                    ala.executeBatch();
                }
                c.commit();
                alarmas.add(nAlarmas);
            }
        } catch (SQLException e) {
            if (c != null) {
                try {
                    c.rollback();
                } catch (SQLException ignorada) {
                    System.err.println(ignorada.getMessage());
                }
            }
            throw new IllegalStateException("No se pudo persistir el lote: " + e.getMessage(), e);
        } finally {
            if (c != null) {
                bd.devolver(c);
            }
        }
    }

    public long recibidos() {
        return recibidos.sum();
    }

    public long alarmas() {
        return alarmas.sum();
    }
}
