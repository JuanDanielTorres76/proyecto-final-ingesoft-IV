package co.edu.icesi.smartgrid.analitica;

import co.edu.icesi.smartgrid.ami.MedidorTopologia;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TopologiaSnapshot {

    public record Trafo(String id, String circuitId, String macromedidorId) {
    }

    private final Map<String, Trafo> trafos;
    private final Map<String, List<MedidorTopologia>> porTrafo;

    private TopologiaSnapshot(Map<String, Trafo> trafos, Map<String, List<MedidorTopologia>> porTrafo) {
        this.trafos = Collections.unmodifiableMap(trafos);
        this.porTrafo = Collections.unmodifiableMap(porTrafo);
    }

    public static TopologiaSnapshot leer(Connection c) throws SQLException {
        Map<String, Trafo> trafos = new LinkedHashMap<>();
        Map<String, List<MedidorTopologia>> porTrafo = new LinkedHashMap<>();
        try (Statement s = c.createStatement()) {
            try (ResultSet r = s.executeQuery("SELECT transformer_id, circuit_id, macromedidor_id FROM transformadores ORDER BY transformer_id")) {
                while (r.next()) {
                    Trafo t = new Trafo(r.getString(1), r.getString(2), r.getString(3));
                    trafos.put(t.id(), t);
                    List<MedidorTopologia> lista = new ArrayList<>();
                    lista.add(new MedidorTopologia(t.macromedidorId(), t.id(), true));
                    porTrafo.put(t.id(), lista);
                }
            }
            try (ResultSet r = s.executeQuery("SELECT meter_id, transformer_id FROM medidores ORDER BY meter_id")) {
                while (r.next()) {
                    List<MedidorTopologia> lista = porTrafo.get(r.getString(2));
                    if (lista != null) {
                        lista.add(new MedidorTopologia(r.getString(1), r.getString(2), false));
                    }
                }
            }
        }
        return new TopologiaSnapshot(trafos, porTrafo);
    }

    public Map<String, Trafo> trafos() {
        return trafos;
    }

    public MedidorTopologia[] copiaSoloLectura(List<String> transformadores) {
        List<MedidorTopologia> copia = new ArrayList<>();
        for (String t : transformadores) {
            for (MedidorTopologia m : porTrafo.getOrDefault(t, List.of())) {
                copia.add(new MedidorTopologia(m.meterId, m.transformerId, m.esMacromedidor));
            }
        }
        return copia.toArray(new MedidorTopologia[0]);
    }
}
