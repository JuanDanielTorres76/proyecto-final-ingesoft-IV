package co.edu.icesi.smartgrid.ingesta;

import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;

import java.util.Map;

public final class IngestaDistribuida {

    public static void main(String[] args) throws Exception {
        Map<String, String> p = new java.util.HashMap<>(Map.of(
                "puerto", "10001",
                "kafka", "localhost:29092,localhost:29093,localhost:29094",
                "hilos", "8"));
        for (int i = 0; i + 1 < args.length; i += 2) {
            p.put(args[i].replace("--", ""), args[i + 1]);
        }
        if (System.getenv("KAFKA_BOOTSTRAP") != null) {
            p.put("kafka", System.getenv("KAFKA_BOOTSTRAP"));
        }
        InitializationData init = new InitializationData();
        init.properties = Util.createProperties();
        init.properties.setProperty("Ice.ThreadPool.Server.Size", p.get("hilos"));
        init.properties.setProperty("Ice.ThreadPool.Server.SizeMax", p.get("hilos"));
        init.properties.setProperty("Ice.MessageSizeMax", "65536");
        try (KafkaPublisher publicador = new KafkaPublisher(p.get("kafka"));
             Communicator communicator = Util.initialize(init)) {
            GatewayIngestaI gateway = new GatewayIngestaI(publicador);
            ObjectAdapter adaptador = communicator.createObjectAdapterWithEndpoints("Ingesta", "tcp -h 0.0.0.0 -p " + p.get("puerto"));
            adaptador.add(gateway, Util.stringToIdentity("IngestaAMI"));
            adaptador.activate();
            System.out.printf("Gateway de ingesta listo: ICE IngestaAMI en el puerto %s, publica en Kafka %s%n", p.get("puerto"), p.get("kafka"));
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor().scheduleAtFixedRate(() ->
                    System.out.printf("  aceptados=%d rechazados=%d%n", gateway.aceptados(), gateway.rechazados()), 10, 10, java.util.concurrent.TimeUnit.SECONDS);
            communicator.waitForShutdown();
        }
    }
}
