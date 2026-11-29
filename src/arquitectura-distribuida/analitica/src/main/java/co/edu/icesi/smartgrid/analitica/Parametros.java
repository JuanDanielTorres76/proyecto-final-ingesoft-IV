package co.edu.icesi.smartgrid.analitica;

import java.util.HashMap;
import java.util.Map;

public final class Parametros {

    private final Map<String, String> valores = new HashMap<>();
    private String comando = "";

    public static Parametros leer(String[] args, Map<String, String> porDefecto) {
        Parametros p = new Parametros();
        p.valores.putAll(porDefecto);
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--")) {
                String clave = args[i].substring(2);
                if (!p.valores.containsKey(clave)) {
                    throw new IllegalArgumentException("Parámetro desconocido: --" + clave);
                }
                p.valores.put(clave, i + 1 < args.length ? args[++i] : "");
            } else {
                p.comando = args[i];
            }
        }
        String entorno = System.getenv("JDBC_URL");
        if (entorno != null && p.valores.containsKey("jdbc") && !java.util.Arrays.asList(args).contains("--jdbc")) {
            p.valores.put("jdbc", entorno);
        }
        return p;
    }

    public String comando(String porDefecto) {
        return comando.isEmpty() ? porDefecto : comando;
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
