package co.edu.icesi.smartgrid.ingesta;

import co.edu.icesi.smartgrid.ami.Datagrama;
import co.edu.icesi.smartgrid.ami.IngestaAMI;
import co.edu.icesi.smartgrid.ami.ResultadoIngesta;
import com.zeroc.Ice.Current;
import org.apache.kafka.clients.producer.RecordMetadata;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.LongAdder;

public final class GatewayIngestaI implements IngestaAMI {

    private static final DateTimeFormatter FORMATO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final KafkaPublisher publicador;
    private final LongAdder aceptados = new LongAdder();
    private final LongAdder rechazados = new LongAdder();

    public GatewayIngestaI(KafkaPublisher publicador) {
        this.publicador = publicador;
    }

    @Override
    public ResultadoIngesta enviarLote(Datagrama[] lote, Current current) {
        List<Future<RecordMetadata>> confirmaciones = new ArrayList<>(lote.length);
        int invalidos = 0;
        for (Datagrama d : lote) {
            if (valido(d)) {
                confirmaciones.add(publicador.publicar(d));
            } else {
                invalidos++;
            }
        }
        for (Future<RecordMetadata> f : confirmaciones) {
            try {
                f.get(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrumpido esperando la confirmación de Kafka", e);
            } catch (ExecutionException | TimeoutException e) {
                throw new IllegalStateException("Kafka no confirmó el lote: " + e.getMessage(), e);
            }
        }
        aceptados.add(confirmaciones.size());
        rechazados.add(invalidos);
        return new ResultadoIngesta(confirmaciones.size(), invalidos);
    }

    @Override
    public boolean enviarDatagrama(Datagrama datagrama, Current current) {
        return enviarLote(new Datagrama[]{datagrama}, current).aceptados == 1;
    }

    private static boolean valido(Datagrama d) {
        if (d.meterId == null || d.meterId.isBlank() || d.transformerId == null || d.transformerId.isBlank()
                || d.cumulativeKwh < 0 || d.voltageRms < 0 || d.activePower < 0) {
            return false;
        }
        try {
            LocalDateTime.parse(d.timestamp, FORMATO);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    public long aceptados() {
        return aceptados.sum();
    }

    public long rechazados() {
        return rechazados.sum();
    }
}
