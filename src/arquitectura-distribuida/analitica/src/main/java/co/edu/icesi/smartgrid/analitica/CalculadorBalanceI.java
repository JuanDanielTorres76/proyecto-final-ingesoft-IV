package co.edu.icesi.smartgrid.analitica;

import co.edu.icesi.smartgrid.ami.Balance;
import co.edu.icesi.smartgrid.ami.BalanceMensual;
import co.edu.icesi.smartgrid.ami.MedidorTopologia;
import co.edu.icesi.smartgrid.ami.ResultadoTarea;
import co.edu.icesi.smartgrid.ami.SospechosoMedidor;
import co.edu.icesi.smartgrid.ami.TareaBalance;
import co.edu.icesi.smartgrid.comun.AnalisisTransformador;
import co.edu.icesi.smartgrid.comun.PoolConexiones;
import com.zeroc.Ice.Current;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

public final class CalculadorBalanceI implements Balance {

    private final PoolConexiones replica;
    private final String nombre;
    private final AtomicLong tareas = new AtomicLong();

    public CalculadorBalanceI(PoolConexiones replica, String nombre) {
        this.replica = replica;
        this.nombre = nombre;
    }

    @Override
    public ResultadoTarea calcularBalance(TareaBalance tarea, Current current) {
        long inicio = System.nanoTime();
        Map<String, String> macroPorTrafo = new HashMap<>();
        for (MedidorTopologia m : tarea.topologia) {
            if (m.esMacromedidor) {
                macroPorTrafo.put(m.transformerId, m.meterId);
            }
        }
        List<BalanceMensual> balances = new ArrayList<>();
        List<SospechosoMedidor> sospechosos = new ArrayList<>();
        long lecturas = 0;
        Connection c = null;
        try {
            c = replica.tomar();
            for (String trafo : tarea.transformadores) {
                AnalisisTransformador.Resultado r = AnalisisTransformador.analizar(c, trafo, macroPorTrafo.get(trafo), tarea.anio);
                lecturas += r.lecturas();
                for (AnalisisTransformador.Balance b : r.balances()) {
                    balances.add(new BalanceMensual(trafo, b.mes(), b.energiaMacroKwh(), b.energiaMedidoresKwh()));
                }
                for (AnalisisTransformador.Sospechoso s : r.ranking()) {
                    sospechosos.add(new SospechosoMedidor(s.meterId(), trafo, s.puntaje(), s.caidaPct(),
                            s.fechaCambio() == null ? "" : s.fechaCambio().toString(), s.eventosTamper(), s.sospechoso()));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Fallo leyendo la réplica: " + e.getMessage(), e);
        } finally {
            if (c != null) {
                replica.devolver(c);
            }
        }
        long ms = (System.nanoTime() - inicio) / 1_000_000;
        System.out.printf("[%s] tarea %s: %d transformadores, %d lecturas, %d ms (total %d tareas)%n",
                nombre, tarea.tareaId, tarea.transformadores.length, lecturas, ms, tareas.incrementAndGet());
        return new ResultadoTarea(tarea.tareaId, balances.toArray(new BalanceMensual[0]),
                sospechosos.toArray(new SospechosoMedidor[0]), lecturas, ms);
    }
}
