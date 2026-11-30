package co.edu.icesi.smartgrid.simulador;

import co.edu.icesi.smartgrid.ami.Datagrama;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

public final class BufferStoreForward {

    private final Path carpeta;
    private final ConcurrentSkipListMap<Long, Datagrama[]> pendientes = new ConcurrentSkipListMap<>();
    private final AtomicLong siguienteSecuencia = new AtomicLong(1);
    private final AtomicInteger datagramas = new AtomicInteger();

    public BufferStoreForward(Path carpeta) {
        this.carpeta = carpeta;
        try {
            Files.createDirectories(carpeta);
            try (Stream<Path> archivos = Files.list(carpeta)) {
                for (Path p : archivos.filter(a -> a.toString().endsWith(".lote")).toList()) {
                    long seq = Long.parseLong(p.getFileName().toString().replace(".lote", ""));
                    Datagrama[] lote = leer(p);
                    pendientes.put(seq, lote);
                    datagramas.addAndGet(lote.length);
                    siguienteSecuencia.accumulateAndGet(seq + 1, Math::max);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public long guardar(Datagrama[] lote) {
        long seq = siguienteSecuencia.getAndIncrement();
        StringBuilder sb = new StringBuilder();
        for (Datagrama d : lote) {
            sb.append(d.meterId).append(';').append(d.transformerId).append(';').append(d.timestamp).append(';')
              .append(d.voltageRms).append(';').append(d.activePower).append(';').append(d.cumulativeKwh).append(';')
              .append(d.eventCode).append(';').append(d.emitidoEnMs).append('\n');
        }
        try {
            Files.writeString(archivo(seq), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        pendientes.put(seq, lote);
        datagramas.addAndGet(lote.length);
        return seq;
    }

    public Map.Entry<Long, Datagrama[]> masAntiguo() {
        return pendientes.firstEntry();
    }

    public void confirmar(long seq) {
        Datagrama[] lote = pendientes.remove(seq);
        if (lote != null) {
            datagramas.addAndGet(-lote.length);
        }
        try {
            Files.deleteIfExists(archivo(seq));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public int datagramasPendientes() {
        return datagramas.get();
    }

    public boolean vacio() {
        return pendientes.isEmpty();
    }

    private Path archivo(long seq) {
        return carpeta.resolve(String.format("%012d.lote", seq));
    }

    private static Datagrama[] leer(Path archivo) throws IOException {
        List<Datagrama> lista = new ArrayList<>();
        for (String linea : Files.readAllLines(archivo, StandardCharsets.UTF_8)) {
            if (linea.isBlank()) {
                continue;
            }
            String[] f = linea.split(";");
            lista.add(new Datagrama(f[0], f[1], f[2], Double.parseDouble(f[3]), Double.parseDouble(f[4]),
                    Double.parseDouble(f[5]), Integer.parseInt(f[6]), Long.parseLong(f[7])));
        }
        return lista.toArray(new Datagrama[0]);
    }
}
