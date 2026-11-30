package co.edu.icesi.smartgrid.monolito;

import co.edu.icesi.smartgrid.comun.AnalisisTransformador;
import co.edu.icesi.smartgrid.comun.CargadorHistorico;
import co.edu.icesi.smartgrid.comun.Json;

import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.InitializationData;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;

import java.nio.file.Path;

public final class MonolitoAMI {

    public static void main(String[] args) throws Exception {
        Opciones op = Opciones.desdeArgumentos(args);
        try (BaseDatos bd = new BaseDatos(op.texto("jdbc"), op.texto("usuario"), op.texto("clave"), op.entero("hilos"))) {
            bd.ejecutarScript("/esquema.sql");
            switch (op.comando()) {
                case "cargar-historico" -> cargarHistorico(bd, op);
                case "analisis-anual" -> analisisAnual(bd, op);
                case "servidor" -> servidor(op, bd);
                default -> throw new IllegalArgumentException("Comando desconocido: " + op.comando()
                        + ". Use servidor, cargar-historico o analisis-anual");
            }
        }
    }

    private static void analisisAnual(BaseDatos bd, Opciones op) throws Exception {
        Path salida = Path.of(op.texto("salida"));
        if (Boolean.parseBoolean(op.texto("calentar"))) {
            AnalisisAnualMonolitico.ejecutar(bd, op.entero("anio"), op.decimal("umbral-critico"), salida.resolve("calentamiento"));
        }
        for (int i = 0; i < op.entero("repeticiones"); i++) {
            AnalisisAnualMonolitico.ejecutar(bd, op.entero("anio"), op.decimal("umbral-critico"), salida);
        }
    }

    private static void cargarHistorico(BaseDatos bd, Opciones op) throws Exception {
        java.sql.Connection c = bd.tomar();
        try {
            CargadorHistorico.cargar(c, op.texto("datos-servidor"), op.entero("anio"));
        } finally {
            bd.devolver(c);
        }
    }

    private static void servidor(Opciones op, BaseDatos bd) throws Exception {
        CatalogoEventos catalogo = new CatalogoEventos();
        catalogo.recargar(bd);
        EstadoRed estado = new EstadoRed();
        estado.cargar(bd);
        if (estado.transformadores() == 0) {
            System.out.println("La topología está vacía: ejecute primero el comando cargar-historico");
        }
        IngestaMonoliticaI ingesta = new IngestaMonoliticaI(bd, catalogo, estado);

        InitializationData init = new InitializationData();
        init.properties = Util.createProperties();
        init.properties.setProperty("Ice.ThreadPool.Server.Size", op.texto("hilos"));
        init.properties.setProperty("Ice.ThreadPool.Server.SizeMax", op.texto("hilos"));
        init.properties.setProperty("Ice.MessageSizeMax", "65536");
        try (Communicator communicator = Util.initialize(init)) {
            ObjectAdapter adaptador = communicator.createObjectAdapterWithEndpoints("Monolito",
                    "tcp -h 0.0.0.0 -p " + op.entero("puerto-ice"));
            adaptador.add(ingesta, Util.stringToIdentity("IngestaAMI"));
            adaptador.activate();
            new ServidorHttp(op.entero("puerto-http"), bd, estado, catalogo, ingesta).iniciar();
            System.out.printf("Monolito AMI listo: ICE IngestaAMI en el puerto %d, dashboard en http://localhost:%d (%d transformadores)%n",
                    op.entero("puerto-ice"), op.entero("puerto-http"), estado.transformadores());
            communicator.waitForShutdown();
        }
    }
}
