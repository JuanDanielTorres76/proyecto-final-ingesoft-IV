package co.edu.icesi.smartgrid.analitica;

import co.edu.icesi.smartgrid.ami.ConsultaPerdidas;
import co.edu.icesi.smartgrid.ami.PerdidaMensual;
import co.edu.icesi.smartgrid.ami.ResumenCierre;
import co.edu.icesi.smartgrid.ami.SospechosoMedidor;
import co.edu.icesi.smartgrid.comun.PoolConexiones;
import com.zeroc.Ice.Current;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class ConsultaPerdidasI implements ConsultaPerdidas {

    private final MasterAnalitica master;
    private final PoolConexiones primaria;

    public ConsultaPerdidasI(MasterAnalitica master, PoolConexiones primaria) {
        this.master = master;
        this.primaria = primaria;
    }

    @Override
    public ResumenCierre ejecutarCierre(int anio, Current current) {
        return master.cierre(anio);
    }

    @Override
    public PerdidaMensual[] consultarAnio(int anio, Current current) {
        List<PerdidaMensual> lista = new ArrayList<>();
        consultar("SELECT transformer_id, circuit_id, mes, energia_macro_kwh, energia_medidores_kwh, perdida_kwh, perdida_pct, critico "
                + "FROM perdidas_mensuales WHERE anio = ? ORDER BY perdida_pct DESC", anio, r -> lista.add(new PerdidaMensual(
                r.getString(1), r.getString(2), r.getInt(3), r.getDouble(4), r.getDouble(5), r.getDouble(6), r.getDouble(7), r.getBoolean(8))));
        return lista.toArray(new PerdidaMensual[0]);
    }

    @Override
    public SospechosoMedidor[] consultarSospechosos(int anio, Current current) {
        List<SospechosoMedidor> lista = new ArrayList<>();
        consultar("SELECT meter_id, transformer_id, puntaje, caida_pct, fecha_cambio, eventos_tamper, sospechoso "
                + "FROM sospechosos WHERE anio = ? AND sospechoso ORDER BY puntaje DESC LIMIT 200", anio, r -> lista.add(new SospechosoMedidor(
                r.getString(1), r.getString(2), r.getDouble(3), r.getDouble(4),
                r.getDate(5) == null ? "" : r.getDate(5).toString(), r.getInt(6), r.getBoolean(7))));
        return lista.toArray(new SospechosoMedidor[0]);
    }

    private interface Fila {
        void leer(ResultSet r) throws SQLException;
    }

    private void consultar(String sql, int anio, Fila fila) {
        Connection c = null;
        try {
            c = primaria.tomar();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, anio);
                try (ResultSet r = ps.executeQuery()) {
                    while (r.next()) {
                        fila.leer(r);
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        } finally {
            if (c != null) {
                primaria.devolver(c);
            }
        }
    }
}
