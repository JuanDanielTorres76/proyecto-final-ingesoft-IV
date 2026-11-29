package co.edu.icesi.smartgrid.comun;

import co.edu.icesi.smartgrid.ami.Datagrama;

public final class DatagramaCodec {

    private DatagramaCodec() {
    }

    public static String aTexto(Datagrama d) {
        return d.meterId + ';' + d.transformerId + ';' + d.timestamp + ';' + d.voltageRms + ';' + d.activePower + ';'
                + d.cumulativeKwh + ';' + d.eventCode + ';' + d.emitidoEnMs;
    }

    public static Datagrama desdeTexto(String texto) {
        String[] f = texto.split(";", -1);
        if (f.length != 8) {
            throw new IllegalArgumentException("Datagrama con " + f.length + " campos: " + texto);
        }
        return new Datagrama(f[0], f[1], f[2], Double.parseDouble(f[3]), Double.parseDouble(f[4]),
                Double.parseDouble(f[5]), Integer.parseInt(f[6]), Long.parseLong(f[7]));
    }
}
