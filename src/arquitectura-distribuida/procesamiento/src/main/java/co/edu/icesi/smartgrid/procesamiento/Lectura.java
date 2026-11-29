package co.edu.icesi.smartgrid.procesamiento;

import java.sql.Timestamp;

public record Lectura(String meterId, String transformerId, Timestamp ts, double voltageRms, double activePower,
                      double cumulativeKwh, int eventCode, long emitidoEnMs) {
}
