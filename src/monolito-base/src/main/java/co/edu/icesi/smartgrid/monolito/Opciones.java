package co.edu.icesi.smartgrid.monolito;

import java.util.HashMap;
import java.util.Map;

public final class Opciones {

    private final Map<String, String> valores = new HashMap<>();
    private String comando = "servidor";

    private Opciones() {
        valores.put("puerto-ice", "10000");
        valores.put("puerto-http", "8080");
        valores.put("jdbc", "jdbc:postgresql://localhost:5433/smartgrid");
        valores.put("usuario", "smartgrid");
        valores.put("clave", "smartgrid");
        valores.put("hilos", "4");
        valores.put("datos-servidor", "/datos");
        valores.put("anio", "2025");
        valores.put("umbral-critico", "7.0");
        valores.put("salida", "resultados");
        valores.put("repeticiones", "1");
        valores.put("calentar", "false");
    }

    public static Opciones desdeArgumentos(String[] args) {
        Opciones o = new Opciones();
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--")) {
                String clave = args[i].substring(2);
                if (!o.valores.containsKey(clave)) {
                    throw new IllegalArgumentException("Parámetro desconocido: --" + clave);
                }
                o.valores.put(clave, i + 1 < args.length ? args[++i] : "");
            } else {
                o.comando = args[i];
            }
        }
        return o;
    }

    public String comando() {
        return comando;
    }

    public String texto(String clave) {
        return valores.get(clave);
    }

    public int entero(String clave) {
        return Integer.parseInt(valores.get(clave).trim());
    }

    public double decimal(String clave) {
        return Double.parseDouble(valores.get(clave).trim());
    }
}
