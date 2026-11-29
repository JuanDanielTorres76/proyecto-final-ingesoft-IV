package co.edu.icesi.smartgrid.procesamiento;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class GestorAlarmas {

    public static final String TOPICO_ALARMAS = "alarmas";

    private static final String INSERTAR = "INSERT INTO alarmas (transformer_id, meter_id, event_code, categoria, prioridad, ts) "
            + "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (meter_id, ts, event_code) DO NOTHING";

    private final ClasificadorEventos clasificador;
    private final KafkaProducer<String, String> productor;

    public GestorAlarmas(ClasificadorEventos clasificador, KafkaProducer<String, String> productor) {
        this.clasificador = clasificador;
        this.productor = productor;
    }

    public List<Lectura> registrar(Connection c, List<Lectura> lecturas) throws SQLException {
        List<Lectura> conAlarma = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(INSERTAR)) {
            for (Lectura l : lecturas) {
                ClasificadorEventos.Clasificacion cl = clasificador.clasificar(l.eventCode());
                if (!cl.generaAlarma()) {
                    continue;
                }
                ps.setString(1, l.transformerId());
                ps.setString(2, l.meterId());
                ps.setInt(3, l.eventCode());
                ps.setString(4, cl.categoria());
                ps.setInt(5, cl.prioridad());
                ps.setTimestamp(6, l.ts());
                ps.addBatch();
                conAlarma.add(l);
            }
            if (!conAlarma.isEmpty()) {
                ps.executeBatch();
            }
        }
        return conAlarma;
    }

    public void publicar(List<Lectura> conAlarma) {
        for (Lectura l : conAlarma) {
            ClasificadorEventos.Clasificacion cl = clasificador.clasificar(l.eventCode());
            productor.send(new ProducerRecord<>(TOPICO_ALARMAS, l.transformerId(), l.transformerId() + ";" + l.meterId() + ";"
                    + l.eventCode() + ";" + cl.categoria() + ";" + cl.prioridad() + ";" + l.ts() + ";" + l.emitidoEnMs()));
        }
    }
}
