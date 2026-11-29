package co.edu.icesi.smartgrid.procesamiento;

import co.edu.icesi.smartgrid.ami.Datagrama;
import co.edu.icesi.smartgrid.comun.DatagramaCodec;

import java.sql.Timestamp;

public final class NormalizadorDatagramas {

    public Lectura normalizar(String texto) {
        Datagrama d = DatagramaCodec.desdeTexto(texto);
        if (d.meterId.isBlank() || d.transformerId.isBlank() || d.cumulativeKwh < 0) {
            throw new IllegalArgumentException("Datagrama inválido: " + texto);
        }
        return new Lectura(d.meterId, d.transformerId, Timestamp.valueOf(d.timestamp), d.voltageRms, d.activePower,
                d.cumulativeKwh, d.eventCode, d.emitidoEnMs);
    }
}
