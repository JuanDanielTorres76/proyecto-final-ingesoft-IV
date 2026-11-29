package co.edu.icesi.smartgrid.analitica;

import co.edu.icesi.smartgrid.ami.BalancePrx;
import co.edu.icesi.smartgrid.ami.CoordinadorPrx;
import co.edu.icesi.smartgrid.comun.PoolConexiones;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;

import java.net.InetAddress;
import java.util.Map;
import java.util.UUID;

public final class WorkerAnalitica {

    public static void main(String[] args) throws Exception {
        Parametros p = Parametros.leer(args, Map.of(
                "jdbc", "jdbc:postgresql://localhost:5435/smartgrid",
                "usuario", "smartgrid",
                "clave", "smartgrid",
                "puerto", "0",
                "hilos", "2",
                "coordinador", "Coordinador:tcp -h localhost -p 10200"));
        String coordinadorEnv = System.getenv("COORDINADOR");
        String coordinador = coordinadorEnv != null ? coordinadorEnv : p.texto("coordinador");
        String nombre = "worker-" + InetAddress.getLocalHost().getHostName() + "-" + UUID.randomUUID().toString().substring(0, 6);

        InitializationData init = new InitializationData();
        init.properties = Util.createProperties();
        init.properties.setProperty("Ice.ThreadPool.Server.Size", p.texto("hilos"));
        init.properties.setProperty("Ice.ThreadPool.Server.SizeMax", p.texto("hilos"));
        init.properties.setProperty("Ice.MessageSizeMax", "262144");
        try (PoolConexiones replica = new PoolConexiones(p.texto("jdbc"), p.texto("usuario"), p.texto("clave"), p.entero("hilos"));
             Communicator communicator = Util.initialize(init)) {
            String host = InetAddress.getLocalHost().getHostAddress();
            ObjectAdapter adaptador = communicator.createObjectAdapterWithEndpoints("Worker",
                    "tcp -h " + host + " -p " + p.entero("puerto"));
            BalancePrx propio = BalancePrx.uncheckedCast(adaptador.add(new CalculadorBalanceI(replica, nombre),
                    Util.stringToIdentity(nombre)));
            adaptador.activate();

            CoordinadorPrx master = CoordinadorPrx.uncheckedCast(communicator.stringToProxy(coordinador));
            java.util.concurrent.ScheduledExecutorService latido = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
            java.util.concurrent.atomic.AtomicBoolean registrado = new java.util.concurrent.atomic.AtomicBoolean(false);
            latido.scheduleWithFixedDelay(() -> {
                try {
                    master.registrarWorker(propio);
                    if (registrado.compareAndSet(false, true)) {
                        System.out.printf("Worker de analítica %s registrado en el Master, leyendo de %s%n", nombre, p.texto("jdbc"));
                    }
                } catch (com.zeroc.Ice.LocalException e) {
                    registrado.set(false);
                    System.out.println("Master no disponible en " + coordinador + ", se reintenta el latido");
                }
            }, 0, 5, java.util.concurrent.TimeUnit.SECONDS);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                latido.shutdownNow();
                try {
                    master.retirarWorker(propio);
                } catch (com.zeroc.Ice.LocalException ignorada) {
                    System.out.println("No se pudo retirar del Master: " + ignorada);
                }
            }));
            communicator.waitForShutdown();
        }
    }
}
