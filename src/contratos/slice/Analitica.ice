#pragma once

["java:package:co.edu.icesi.smartgrid"]
module ami
{
    sequence<string> ListaIds;

    struct MedidorTopologia
    {
        string meterId;
        string transformerId;
    }

    sequence<MedidorTopologia> TopologiaParcial;

    struct TareaBalance
    {
        string tareaId;
        int anio;
        ListaIds transformadores;
        TopologiaParcial topologia;
    }

    struct BalanceMensual
    {
        string transformerId;
        int mes;
        double energiaMacroKwh;
        double energiaMedidoresKwh;
    }

    sequence<BalanceMensual> ResultadoParcial;

    interface Balance
    {
        ResultadoParcial calcularBalance(TareaBalance tarea);
    }

    struct PerdidaMensual
    {
        string transformerId;
        string circuitId;
        int mes;
        double energiaMacroKwh;
        double energiaMedidoresKwh;
        double perdidaKwh;
        double perdidaPct;
        bool critico;
    }

    sequence<PerdidaMensual> ResultadosPerdidas;

    struct ResumenCierre
    {
        int anio;
        int transformadores;
        int criticos;
        long duracionMs;
        int workers;
    }

    interface ConsultaPerdidas
    {
        ResumenCierre ejecutarCierre(int anio);
        ResultadosPerdidas consultarAnio(int anio);
    }
}
