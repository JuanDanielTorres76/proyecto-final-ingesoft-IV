package co.edu.icesi.smartgrid.cod;

import co.edu.icesi.smartgrid.ami.ConsultaPerdidasPrx;
import co.edu.icesi.smartgrid.ami.PerdidaMensual;
import co.edu.icesi.smartgrid.ami.ResumenCierre;
import co.edu.icesi.smartgrid.ami.SospechosoMedidor;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.Util;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ConsolaPerdidasService {

    private final Communicator communicator;
    private final ConsultaPerdidasPrx master;

    public ConsolaPerdidasService(@Value("${smartgrid.master-endpoint}") String endpoint) {
        InitializationData init = new InitializationData();
        init.properties = Util.createProperties();
        init.properties.setProperty("Ice.Default.InvocationTimeout", "1800000");
        init.properties.setProperty("Ice.MessageSizeMax", "262144");
        this.communicator = Util.initialize(init);
        this.master = ConsultaPerdidasPrx.uncheckedCast(communicator.stringToProxy(endpoint));
    }

    public List<Map<String, Object>> perdidas(int anio) {
        List<Map<String, Object>> lista = new ArrayList<>();
        for (PerdidaMensual p : master.consultarAnio(anio)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("transformador", p.transformerId);
            m.put("circuito", p.circuitId);
            m.put("mes", p.mes);
            m.put("macro", p.energiaMacroKwh);
            m.put("medidores", p.energiaMedidoresKwh);
            m.put("perdida", p.perdidaKwh);
            m.put("pct", p.perdidaPct);
            m.put("critico", p.critico);
            lista.add(m);
        }
        return lista;
    }

    public List<Map<String, Object>> sospechosos(int anio) {
        List<Map<String, Object>> lista = new ArrayList<>();
        for (SospechosoMedidor s : master.consultarSospechosos(anio)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("medidor", s.meterId);
            m.put("transformador", s.transformerId);
            m.put("puntaje", s.puntaje);
            m.put("caida", s.caidaPct);
            m.put("desde", s.fechaCambio);
            m.put("tamper", s.eventosTamper);
            lista.add(m);
        }
        return lista;
    }

    public Map<String, Object> cierre(int anio) {
        ResumenCierre r = master.ejecutarCierre(anio);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("anio", r.anio);
        m.put("workers", r.workers);
        m.put("transformadores", r.transformadores);
        m.put("lecturas", r.lecturas);
        m.put("criticos", r.criticos);
        m.put("sospechosos", r.sospechosos);
        m.put("duracionMs", r.duracionMs);
        return m;
    }

    @PreDestroy
    public void cerrar() {
        communicator.destroy();
    }
}
