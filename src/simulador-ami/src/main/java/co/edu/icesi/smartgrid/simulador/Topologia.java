package co.edu.icesi.smartgrid.simulador;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Topologia {

    public record Transformador(String id, String circuitId, double capacidadKva, String macromedidorId) {
    }

    public record Medidor(String id, String transformerId, String circuitId, String tipoCliente, int estrato) {
    }

    private final Map<String, Transformador> transformadores = new LinkedHashMap<>();
    private final List<Medidor> medidores = new ArrayList<>();

    public static Topologia cargar(Path carpetaDatos) throws IOException {
        Topologia t = new Topologia();
        for (String[] f : leer(carpetaDatos.resolve("transformadores.csv"))) {
            t.transformadores.put(f[0], new Transformador(f[0], f[1], Double.parseDouble(f[2]), f[3]));
        }
        for (String[] f : leer(carpetaDatos.resolve("medidores.csv"))) {
            int estrato = f[4].isBlank() ? 0 : Integer.parseInt(f[4]);
            t.medidores.add(new Medidor(f[0], f[1], f[2], f[3], estrato));
        }
        return t;
    }

    private static List<String[]> leer(Path archivo) throws IOException {
        List<String> lineas = Files.readAllLines(archivo, StandardCharsets.UTF_8);
        List<String[]> filas = new ArrayList<>();
        for (int i = 1; i < lineas.size(); i++) {
            if (!lineas.get(i).isBlank()) {
                filas.add(lineas.get(i).split(",", -1));
            }
        }
        return filas;
    }

    public List<Medidor> medidoresEscalados(int cantidad) {
        if (cantidad <= 0 || cantidad == medidores.size()) {
            return List.copyOf(medidores);
        }
        List<Medidor> resultado = new ArrayList<>(cantidad);
        for (int i = 0; i < cantidad; i++) {
            Medidor base = medidores.get(i % medidores.size());
            String id = i < medidores.size() ? base.id() : String.format("SMX%07d", i);
            resultado.add(new Medidor(id, base.transformerId(), base.circuitId(), base.tipoCliente(), base.estrato()));
        }
        return resultado;
    }

    public int medidoresOriginales(String transformerId) {
        int n = 0;
        for (Medidor m : medidores) {
            if (m.transformerId().equals(transformerId)) {
                n++;
            }
        }
        return n;
    }

    public Map<String, Transformador> transformadores() {
        return transformadores;
    }
}
