package co.edu.icesi.smartgrid.analitica;

import co.edu.icesi.smartgrid.ami.BalancePrx;
import co.edu.icesi.smartgrid.ami.Coordinador;
import com.zeroc.Ice.Current;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CoordinadorI implements Coordinador {

    private static final long VENCIMIENTO_LATIDO_MS = 15_000;

    private record Registro(BalancePrx proxy, long ultimoLatidoMs) {
    }

    private final Map<String, Registro> workers = new ConcurrentHashMap<>();

    @Override
    public void registrarWorker(BalancePrx worker, Current current) {
        String id = clave(worker);
        if (workers.put(id, new Registro(worker, System.currentTimeMillis())) == null) {
            System.out.println("Worker registrado: " + id + " (total " + vivos().size() + ")");
        }
    }

    @Override
    public void retirarWorker(BalancePrx worker, Current current) {
        retirar(worker);
    }

    public void retirar(BalancePrx worker) {
        if (worker != null && workers.remove(clave(worker)) != null) {
            System.out.println("Worker retirado: " + clave(worker) + " (quedan " + vivos().size() + ")");
        }
    }

    public List<BalancePrx> vivos() {
        long ahora = System.currentTimeMillis();
        List<BalancePrx> lista = new ArrayList<>();
        workers.values().removeIf(r -> ahora - r.ultimoLatidoMs() > VENCIMIENTO_LATIDO_MS);
        workers.values().forEach(r -> lista.add(r.proxy()));
        return lista;
    }

    private static String clave(BalancePrx worker) {
        return com.zeroc.Ice.Util.identityToString(worker.ice_getIdentity());
    }
}
