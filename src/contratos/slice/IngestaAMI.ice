#pragma once

["java:package:co.edu.icesi.smartgrid"]
module ami
{
    struct Datagrama
    {
        string meterId;
        string transformerId;
        string timestamp;
        double voltageRms;
        double activePower;
        double cumulativeKwh;
        int eventCode;
        long emitidoEnMs;
    }

    sequence<Datagrama> LoteDatagramas;

    struct ResultadoIngesta
    {
        int aceptados;
        int rechazados;
    }

    interface IngestaAMI
    {
        ResultadoIngesta enviarLote(LoteDatagramas lote);
        bool enviarDatagrama(Datagrama datagrama);
    }
}
