#pragma once

["java:package:co.edu.icesi.smartgrid"]
module ami
{
    sequence<string> ListaIds;

    struct MedidorTopologia
    {
        string meterId;
        string transformerId;
        bool esMacromedidor;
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

    sequence<BalanceMensual> BalancesMensuales;

    struct SospechosoMedidor
    {
        string meterId;
        string transformerId;
        double puntaje;
        double caidaPct;
        string fechaCambio;
        int eventosTamper;
        bool sospechoso;
    }

    sequence<SospechosoMedidor> Sospechosos;

    struct ResultadoTarea
    {
        string tareaId;
        BalancesMensuales balances;
        Sospechosos sospechosos;
        long lecturas;
        long duracionMs;
    }

    interface Balance
    {
        ResultadoTarea calcularBalance(TareaBalance tarea);
    }

    interface Coordinador
    {
        void registrarWorker(Balance* worker);
        void retirarWorker(Balance* worker);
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
        long lecturas;
        int criticos;
        int sospechosos;
        long duracionMs;
        int workers;
    }

    interface ConsultaPerdidas
    {
        ResumenCierre ejecutarCierre(int anio);
        ResultadosPerdidas consultarAnio(int anio);
        Sospechosos consultarSospechosos(int anio);
    }
}
