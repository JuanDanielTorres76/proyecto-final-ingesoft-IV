package co.edu.icesi.smartgrid.analitica;

import co.edu.icesi.smartgrid.ami.TareaBalance;

import java.util.ArrayList;
import java.util.List;

public final class TareaBalanceFactory {

    private TareaBalanceFactory() {
    }

    public static List<TareaBalance> crearTareas(TopologiaSnapshot topologia, int anio, int trafosPorTarea) {
        List<TareaBalance> tareas = new ArrayList<>();
        List<String> grupo = new ArrayList<>();
        int n = 0;
        for (String trafo : topologia.trafos().keySet()) {
            grupo.add(trafo);
            if (grupo.size() == trafosPorTarea) {
                tareas.add(nueva(topologia, anio, grupo, ++n));
                grupo = new ArrayList<>();
            }
        }
        if (!grupo.isEmpty()) {
            tareas.add(nueva(topologia, anio, grupo, ++n));
        }
        return tareas;
    }

    private static TareaBalance nueva(TopologiaSnapshot topologia, int anio, List<String> trafos, int n) {
        return new TareaBalance(String.format("T%04d", n), anio, trafos.toArray(new String[0]), topologia.copiaSoloLectura(trafos));
    }
}
