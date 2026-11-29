package co.edu.icesi.smartgrid.simulador;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Configuracion {

    private final Map<String, String> valores = new HashMap<>();

    private Configuracion() {
        valores.put("endpoint", "IngestaAMI:tcp -h localhost -p 10000");
        valores.put("datos", "datos");
        valores.put("escenario", "normal");
        valores.put("medidores", "0");
        valores.put("periodo", "30");
        valores.put("duracion", "60");
        valores.put("lote", "200");
        valores.put("intervalo-lote", "500");
        valores.put("confiable", "true");
        valores.put("circuito-corte", "C03");
        valores.put("inicio-corte", "20");
        valores.put("duracion-corte", "20");
        valores.put("rampa", "500,1000,2000,4000,8000");
        valores.put("duracion-etapa", "30");
        valores.put("falla-red", "");
        valores.put("hilos", "16");
        valores.put("timeout", "5000");
        valores.put("drenado", "30");
        valores.put("salida", "resultados");
        valores.put("etiqueta", "");
        valores.put("url-reportes", "");
        valores.put("token-url", "");
        valores.put("client-id", "terminal-campo");
        valores.put("client-secret", "terminal-secreto");
        valores.put("semilla", "2026");
    }

    public static Configuracion desdeArgumentos(String[] args) {
        Configuracion c = new Configuracion();
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--")) {
                String clave = args[i].substring(2);
                if (!c.valores.containsKey(clave)) {
                    throw new IllegalArgumentException("Parámetro desconocido: --" + clave);
                }
                String valor = i + 1 < args.length && !args[i + 1].startsWith("--") ? args[++i] : "true";
                c.valores.put(clave, valor);
            }
        }
        if (c.texto("etiqueta").isEmpty()) {
            c.valores.put("etiqueta", c.texto("escenario") + "_" + System.currentTimeMillis());
        }
        return c;
    }

    public String texto(String clave) {
        return valores.get(clave);
    }

    public int entero(String clave) {
        return Integer.parseInt(valores.get(clave).trim());
    }

    public long largo(String clave) {
        return Long.parseLong(valores.get(clave).trim());
    }

    public boolean booleano(String clave) {
        return Boolean.parseBoolean(valores.get(clave).trim());
    }

    public List<Integer> listaEnteros(String clave) {
        List<Integer> lista = new ArrayList<>();
        for (String parte : valores.get(clave).split(",")) {
            if (!parte.isBlank()) {
                lista.add(Integer.parseInt(parte.trim()));
            }
        }
        return lista;
    }

    public Map<String, String> todos() {
        return Map.copyOf(valores);
    }
}
