package co.edu.icesi.smartgrid.analitica;

import co.edu.icesi.smartgrid.ami.BalanceMensual;
import co.edu.icesi.smartgrid.ami.BalancePrx;
import co.edu.icesi.smartgrid.ami.ConsultaPerdidasPrx;
import co.edu.icesi.smartgrid.ami.ResultadoTarea;
import co.edu.icesi.smartgrid.ami.ResumenCierre;
import co.edu.icesi.smartgrid.ami.SospechosoMedidor;
import co.edu.icesi.smartgrid.ami.TareaBalance;
import co.edu.icesi.smartgrid.comun.CargadorHistorico;
import co.edu.icesi.smartgrid.comun.PoolConexiones;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class MasterAnalitica {

    private static final String GUARDAR_PERDIDA = "INSERT INTO perdidas_mensuales (anio, transformer_id, circuit_id, mes, energia_macro_kwh, "
            + "energia_medidores_kwh, perdida_kwh, perdida_pct, critico, calculado_por) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'distribuido') "
            + "ON CONFLICT (anio, transformer_id, mes) DO UPDATE SET energia_macro_kwh = EXCLUDED.energia_macro_kwh, "
            + "energia_medidores_kwh = EXCLUDED.energia_medidores_kwh, perdida_kwh = EXCLUDED.perdida_kwh, "
            + "perdida_pct = EXCLUDED.perdida_pct, critico = EXCLUDED.critico, calculado_por = EXCLUDED.calculado_por";
    private static final String GUARDAR_SOSPECHOSO = "INSERT INTO sospechosos (anio, meter_id, transformer_id, circuit_id, puntaje, caida_pct, "
            + "fecha_cambio, eventos_tamper, sospechoso, calculado_por) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'distribuido') "
            + "ON CONFLICT (anio, meter_id) DO UPDATE SET puntaje = EXCLUDED.puntaje, caida_pct = EXCLUDED.caida_pct, "
            + "fecha_cambio = EXCLUDED.fecha_cambio, eventos_tamper = EXCLUDED.eventos_tamper, sospechoso = EXCLUDED.sospechoso, "
            + "calculado_por = EXCLUDED.calculado_por";

    private final PoolConexiones primaria;
    private final CoordinadorI coordinador;
    private final double umbral;
    private final int trafosPorTarea;
    private final int hilosPorWorker;

    public MasterAnalitica(PoolConexiones primaria, CoordinadorI coordinador, double umbral, int trafosPorTarea, int hilosPorWorker) {
        this.primaria = primaria;
        this.coordinador = coordinador;
        this.umbral = umbral;
        this.trafosPorTarea = trafosPorTarea;
        this.hilosPorWorker = hilosPorWorker;
    }

    public static void main(String[] args) throws Exception {
        Parametros p = Parametros.leer(args, Map.ofEntries(
                Map.entry("jdbc", "jdbc:postgresql://localhost:5434/smartgrid"),
                Map.entry("usuario", "smartgrid"),
                Map.entry("clave", "smartgrid"),
                Map.entry("puerto", "10200"),
                Map.entry("anio", "2025"),
                Map.entry("umbral-critico", "7.0"),
                Map.entry("trafos-por-tarea", "2"),
                Map.entry("hilos-por-worker", "1"),
                Map.entry("master", "ConsultaPerdidas:tcp -h localhost -p 10200"),
                Map.entry("datos-servidor", "/datos"),
                Map.entry("salida", "resultados")));
        switch (p.comando("servidor")) {
            case "servidor" -> servidor(p);
            case "cierre" -> cierreRemoto(p);
            case "cargar-historico" -> {
                try (PoolConexiones bd = new PoolConexiones(p.texto("jdbc"), p.texto("usuario"), p.texto("clave"), 1)) {
                    Connection c = bd.tomar();
                    try {
                        CargadorHistorico.cargar(c, p.texto("datos-servidor"), p.entero("anio"));
                    } finally {
                        bd.devolver(c);
                    }
                }
            }
            default -> throw new IllegalArgumentException("Use servidor, cierre o cargar-historico");
        }
    }

    private static void servidor(Parametros p) throws Exception {
        InitializationData init = new InitializationData();
        init.properties = Util.createProperties();
        init.properties.setProperty("Ice.ThreadPool.Server.Size", "4");
        init.properties.setProperty("Ice.ThreadPool.Client.Size", "16");
        init.properties.setProperty("Ice.MessageSizeMax", "262144");
        init.properties.setProperty("Ice.Default.InvocationTimeout", "600000");
        try (PoolConexiones primaria = new PoolConexiones(p.texto("jdbc"), p.texto("usuario"), p.texto("clave"), 2);
             Communicator communicator = Util.initialize(init)) {
            CoordinadorI coordinador = new CoordinadorI();
            MasterAnalitica master = new MasterAnalitica(primaria, coordinador, p.decimal("umbral-critico"),
                    p.entero("trafos-por-tarea"), p.entero("hilos-por-worker"));
            ObjectAdapter adaptador = communicator.createObjectAdapterWithEndpoints("Master", "tcp -h 0.0.0.0 -p " + p.entero("puerto"));
            adaptador.add(coordinador, Util.stringToIdentity("Coordinador"));
            adaptador.add(new ConsultaPerdidasI(master, primaria), Util.stringToIdentity("ConsultaPerdidas"));
            adaptador.activate();
            System.out.printf("Master de analítica listo en el puerto %d (Coordinador y ConsultaPerdidas)%n", p.entero("puerto"));
            communicator.waitForShutdown();
        }
    }

    private static void cierreRemoto(Parametros p) throws Exception {
        InitializationData init = new InitializationData();
        init.properties = Util.createProperties();
        init.properties.setProperty("Ice.Default.InvocationTimeout", "1800000");
        init.properties.setProperty("Ice.MessageSizeMax", "262144");
        try (Communicator communicator = Util.initialize(init)) {
            ConsultaPerdidasPrx master = ConsultaPerdidasPrx.checkedCast(communicator.stringToProxy(p.texto("master")));
            long inicio = System.nanoTime();
            ResumenCierre r = master.ejecutarCierre(p.entero("anio"));
            long totalMs = (System.nanoTime() - inicio) / 1_000_000;
            System.out.printf(Locale.ROOT, "Análisis anual %d (distribuido, %d workers): %d transformadores, %,d lecturas, %d meses-trafo críticos, %d medidores sospechosos, %d ms en el Master, %d ms de punta a punta%n",
                    r.anio, r.workers, r.transformadores, r.lecturas, r.criticos, r.sospechosos, r.duracionMs, totalMs);
            Path salida = Path.of(p.texto("salida"));
            Files.createDirectories(salida);
            Path archivo = salida.resolve("analisis_distribuido_" + r.anio + "_" + r.workers + "w_" + System.currentTimeMillis() + ".csv");
            try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(archivo, StandardCharsets.UTF_8))) {
                w.println("implementacion,anio,workers,transformadores,lecturas,criticos,sospechosos,duracion_master_ms,duracion_total_ms");
                w.printf(Locale.ROOT, "distribuido,%d,%d,%d,%d,%d,%d,%d,%d%n", r.anio, r.workers, r.transformadores, r.lecturas,
                        r.criticos, r.sospechosos, r.duracionMs, totalMs);
            }
            System.out.println("Resultado guardado en " + archivo);
        }
    }

    public synchronized ResumenCierre cierre(int anio) {
        long inicio = System.nanoTime();
        List<BalancePrx> workers = coordinador.vivos();
        if (workers.isEmpty()) {
            throw new IllegalStateException("No hay workers de analítica registrados");
        }
        TopologiaSnapshot topologia;
        Connection c = null;
        try {
            c = primaria.tomar();
            topologia = TopologiaSnapshot.leer(c);
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        } finally {
            if (c != null) {
                primaria.devolver(c);
            }
        }
        List<TareaBalance> tareas = TareaBalanceFactory.crearTareas(topologia, anio, trafosPorTarea);
        LinkedBlockingQueue<TareaBalance> cola = new LinkedBlockingQueue<>(tareas);
        ConcurrentLinkedQueue<ResultadoTarea> resultados = new ConcurrentLinkedQueue<>();
        AtomicInteger completadas = new AtomicInteger();
        int total = tareas.size();
        ExecutorService pool = Executors.newFixedThreadPool(workers.size() * hilosPorWorker);
        for (BalancePrx worker : workers) {
            for (int h = 0; h < hilosPorWorker; h++) {
                pool.submit(() -> {
                    while (completadas.get() < total) {
                        TareaBalance tarea;
                        try {
                            tarea = cola.poll(200, TimeUnit.MILLISECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                        if (tarea == null) {
                            continue;
                        }
                        try {
                            resultados.add(worker.calcularBalance(tarea));
                            completadas.incrementAndGet();
                        } catch (com.zeroc.Ice.LocalException e) {
                            cola.add(tarea);
                            coordinador.retirar(worker);
                            System.out.println("Worker caído, su tarea " + tarea.tareaId + " vuelve a la cola: " + e);
                            return;
                        }
                    }
                });
            }
        }
        pool.shutdown();
        try {
            pool.awaitTermination(1, TimeUnit.HOURS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (completadas.get() < total) {
            throw new IllegalStateException("Quedaron " + (total - completadas.get()) + " tareas sin worker disponible");
        }
        int[] conteo = guardar(anio, topologia, resultados, workers.size());
        long lecturas = resultados.stream().mapToLong(r -> r.lecturas).sum();
        long ms = (System.nanoTime() - inicio) / 1_000_000;
        System.out.printf("Cierre %d: %d tareas en %d workers, %d ms%n", anio, total, workers.size(), ms);
        return new ResumenCierre(anio, topologia.trafos().size(), lecturas, conteo[0], conteo[1], ms, workers.size());
    }

    private int[] guardar(int anio, TopologiaSnapshot topologia, Iterable<ResultadoTarea> resultados, int workers) {
        int criticos = 0;
        int sospechosos = 0;
        Connection c = null;
        try {
            c = primaria.tomar();
            c.setAutoCommit(false);
            try (PreparedStatement g = c.prepareStatement(GUARDAR_PERDIDA); PreparedStatement gs = c.prepareStatement(GUARDAR_SOSPECHOSO)) {
                for (ResultadoTarea r : resultados) {
                    for (BalanceMensual b : r.balances) {
                        double perdida = b.energiaMacroKwh - b.energiaMedidoresKwh;
                        double pct = b.energiaMacroKwh > 0 ? perdida / b.energiaMacroKwh * 100 : 0;
                        boolean critico = pct > umbral;
                        criticos += critico ? 1 : 0;
                        g.setInt(1, anio);
                        g.setString(2, b.transformerId);
                        g.setString(3, topologia.trafos().get(b.transformerId).circuitId());
                        g.setInt(4, b.mes);
                        g.setDouble(5, b.energiaMacroKwh);
                        g.setDouble(6, b.energiaMedidoresKwh);
                        g.setDouble(7, perdida);
                        g.setDouble(8, pct);
                        g.setBoolean(9, critico);
                        g.addBatch();
                    }
                    for (SospechosoMedidor s : r.sospechosos) {
                        sospechosos += s.sospechoso ? 1 : 0;
                        gs.setInt(1, anio);
                        gs.setString(2, s.meterId);
                        gs.setString(3, s.transformerId);
                        gs.setString(4, topologia.trafos().get(s.transformerId).circuitId());
                        gs.setDouble(5, s.puntaje);
                        gs.setDouble(6, s.caidaPct);
                        gs.setObject(7, s.fechaCambio.isEmpty() ? null : LocalDate.parse(s.fechaCambio));
                        gs.setInt(8, s.eventosTamper);
                        gs.setBoolean(9, s.sospechoso);
                        gs.addBatch();
                    }
                }
                g.executeBatch();
                gs.executeBatch();
            }
            c.commit();
            c.setAutoCommit(true);
        } catch (SQLException e) {
            throw new IllegalStateException("No se pudieron guardar los resultados: " + e.getMessage(), e);
        } finally {
            if (c != null) {
                primaria.devolver(c);
            }
        }
        return new int[]{criticos, sospechosos};
    }
}
