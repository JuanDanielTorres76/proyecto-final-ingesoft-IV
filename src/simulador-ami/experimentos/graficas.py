import glob
import os
import re
import sys

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
import pandas as pd

SALIDA = sys.argv[1] if len(sys.argv) > 1 else "resultados/experimentos"
GRAFICAS = os.path.join(SALIDA, "graficas")
os.makedirs(GRAFICAS, exist_ok=True)

AZUL, NARANJA, AGUA, AMARILLO = "#257de0", "#f47230", "#00b894", "#f2a600"
TEXTO, SECUNDARIO, REJILLA = "#1a1a1a", "#6b6b6b", "#e6e6e6"
COLOR = {"monolito": AZUL, "distribuido": NARANJA, "1w": NARANJA, "2w": AGUA, "4w": AMARILLO}
MARCA = {"monolito": "o", "distribuido": "s", "1w": "s", "2w": "^", "4w": "D"}
NOMBRE = {"monolito": "Monolito", "distribuido": "Distribuida", "1w": "Distribuida · 1 worker",
          "2w": "Distribuida · 2 workers", "4w": "Distribuida · 4 workers"}

plt.rcParams.update({
    "font.family": "DejaVu Sans", "font.size": 10, "axes.edgecolor": SECUNDARIO, "axes.labelcolor": TEXTO,
    "xtick.color": SECUNDARIO, "ytick.color": SECUNDARIO, "axes.spines.top": False, "axes.spines.right": False,
    "axes.grid": True, "grid.color": REJILLA, "grid.linewidth": 0.8, "axes.axisbelow": True,
    "legend.frameon": False, "figure.dpi": 100, "savefig.dpi": 200, "savefig.bbox": "tight",
})

resumen = []


def anotar(fila):
    resumen.append(fila)


def guardar(fig, nombre):
    ruta = os.path.join(GRAFICAS, nombre)
    fig.savefig(ruta)
    plt.close(fig)
    print("Gráfica:", ruta)


def leer_resumen(archivo):
    d = pd.read_csv(archivo, header=0, names=["metrica", "valor"], dtype=str)
    return dict(zip(d.metrica, d.valor))


def rango_cercano(serie, p):
    v = sorted(serie)
    return v[max(0, -(-int(p * len(v) * 1000) // 1000) - 1)]


def etiqueta_final(ax, x, y, texto, color):
    ax.annotate(texto, (x, y), xytext=(6, 0), textcoords="offset points", va="center", color=TEXTO, fontsize=9)


def qaw1():
    filas = []
    for archivo in glob.glob(os.path.join(SALIDA, "qaw1", "qaw1_*_serie.csv")):
        impl = re.search(r"qaw1_(\w+?)_r(\d+)_serie", archivo)
        s = pd.read_csv(archivo)
        if s.empty:
            continue
        s["orden"] = s.groupby("tasa_objetivo").cumcount()
        s = s[s.orden >= 3]
        g = s.groupby("tasa_objetivo").agg(throughput=("aceptados", "mean"), p95=("latencia_p95_ms", "median")).reset_index()
        g["impl"], g["rep"] = impl.group(1), impl.group(2)
        filas.append(g)
    if not filas:
        return
    d = pd.concat(filas)
    m = d.groupby(["impl", "tasa_objetivo"]).agg(throughput=("throughput", "mean"), sd=("throughput", "std"),
                                                 p95=("p95", "mean"), n=("rep", "nunique")).reset_index()
    for _, r in m.iterrows():
        anotar(dict(qaw="QAW-1", implementacion=r.impl, configuracion=f"objetivo {int(r.tasa_objetivo)} dps",
                    metrica="throughput_dps", media=round(r.throughput, 1), desviacion=round(r.sd if pd.notna(r.sd) else 0, 1), n=int(r.n)))
        anotar(dict(qaw="QAW-1", implementacion=r.impl, configuracion=f"objetivo {int(r.tasa_objetivo)} dps",
                    metrica="latencia_lote_p95_ms", media=round(r.p95, 1), desviacion="", n=int(r.n)))

    fig, ax = plt.subplots(figsize=(7.5, 4.2))
    tasas = sorted(m.tasa_objetivo.unique())
    ax.plot(tasas, tasas, color=SECUNDARIO, linestyle="--", linewidth=1.2)
    ax.annotate("Ideal", (tasas[-1], tasas[-1]), xytext=(-8, 8), textcoords="offset points", ha="right", va="bottom", color=SECUNDARIO, fontsize=9)
    for impl in ["monolito", "distribuido"]:
        x = m[m.impl == impl].sort_values("tasa_objetivo")
        if x.empty:
            continue
        ax.plot(x.tasa_objetivo, x.throughput, color=COLOR[impl], marker=MARCA[impl], markersize=7, linewidth=2, label=NOMBRE[impl])
        etiqueta_final(ax, x.tasa_objetivo.iloc[-1], x.throughput.iloc[-1], NOMBRE[impl], COLOR[impl])
    ax.set_xscale("log", base=2)
    ax.set_xticks(tasas)
    ax.set_xticklabels([f"{int(t):,}".replace(",", ".") for t in tasas])
    ax.set_xlabel("Tasa objetivo del simulador (datagramas/s)")
    ax.set_ylabel("Datagramas aceptados por segundo")
    ax.set_title("QAW-1 · Throughput sostenido frente a la carga", loc="left", color=TEXTO, fontsize=12)
    ax.legend(loc="upper left")
    guardar(fig, "qaw1_throughput.png")

    fig, ax = plt.subplots(figsize=(7.5, 4.2))
    for impl in ["monolito", "distribuido"]:
        x = m[m.impl == impl].sort_values("tasa_objetivo")
        if x.empty:
            continue
        ax.plot(x.tasa_objetivo, x.p95, color=COLOR[impl], marker=MARCA[impl], markersize=7, linewidth=2, label=NOMBRE[impl])
        etiqueta_final(ax, x.tasa_objetivo.iloc[-1], x.p95.iloc[-1], f"{x.p95.iloc[-1]:.0f} ms", COLOR[impl])
    ax.set_xscale("log", base=2)
    ax.set_xticks(tasas)
    ax.set_xticklabels([f"{int(t):,}".replace(",", ".") for t in tasas])
    ax.set_xlabel("Tasa objetivo del simulador (datagramas/s)")
    ax.set_ylabel("Latencia p95 de confirmación del lote (ms)")
    ax.set_title("QAW-1 · Latencia de ingesta frente a la carga", loc="left", color=TEXTO, fontsize=12)
    ax.legend(loc="upper left")
    guardar(fig, "qaw1_latencia.png")


def qaw2():
    filas = []
    for archivo in glob.glob(os.path.join(SALIDA, "qaw2", "qaw2*_resumen.csv")):
        nombre = os.path.basename(archivo)
        mt = re.match(r"qaw2(red|caida)_(.+?)_r(\d+)_resumen\.csv", nombre)
        if not mt:
            continue
        r = leer_resumen(archivo)
        filas.append(dict(prueba=mt.group(1), config=mt.group(2), rep=mt.group(3),
                          missing=float(r.get("missing_rate_pct", 0)), criticos=int(r.get("criticos_generados", 0)),
                          criticos_perdidos=int(r.get("criticos_perdidos", 0)), reintentos=int(r.get("reintentos", 0))))
    if filas:
        d = pd.DataFrame(filas)
        m = d.groupby(["prueba", "config"]).agg(missing=("missing", "mean"), sd=("missing", "std"),
                                               perdidos=("criticos_perdidos", "mean"), n=("rep", "nunique")).reset_index()
        for _, r in m.iterrows():
            anotar(dict(qaw="QAW-2", implementacion=r.config, configuracion="red caída 30 s" if r.prueba == "red" else "caída de un nodo",
                        metrica="missing_rate_pct", media=round(r.missing, 2), desviacion=round(r.sd if pd.notna(r.sd) else 0, 2), n=int(r.n)))
            anotar(dict(qaw="QAW-2", implementacion=r.config, configuracion="red caída 30 s" if r.prueba == "red" else "caída de un nodo",
                        metrica="criticos_perdidos", media=round(r.perdidos, 1), desviacion="", n=int(r.n)))
        etiquetas = {"red/monolito-sinRM": "Monolito · red caída", "red/distribuido-sinRM": "Distribuida sin RM · red caída",
                     "red/distribuido-conRM": "Distribuida con RM · red caída", "caida/monolito": "Monolito · cae el proceso",
                     "caida/distribuido": "Distribuida · cae un worker"}
        orden = [k for k in etiquetas if k in {f"{a}/{b}" for a, b in zip(m.prueba, m.config)}]
        valores = [m[(m.prueba + "/" + m.config) == k].missing.iloc[0] for k in orden]
        colores = [AZUL if "monolito" in k else NARANJA for k in orden]
        fig, ax = plt.subplots(figsize=(7.5, 0.6 * len(orden) + 1.4))
        y = range(len(orden))
        ax.barh(list(y), valores, color=colores, height=0.55)
        for i, v in enumerate(valores):
            ax.annotate(f"{v:.2f} %", (v, i), xytext=(6, 0), textcoords="offset points", va="center", color=TEXTO, fontsize=9)
        ax.set_yticks(list(y))
        ax.set_yticklabels([etiquetas[k] for k in orden])
        ax.invert_yaxis()
        ax.set_xlabel("Datagramas perdidos (Missing Rate, %)")
        ax.set_title("QAW-2 · Pérdida de datagramas ante fallas", loc="left", color=TEXTO, fontsize=12)
        ax.grid(axis="y", visible=False)
        guardar(fig, "qaw2_perdidas.png")

    lags = sorted(glob.glob(os.path.join(SALIDA, "qaw2", "qaw2lag_distribuido_r*.csv")))
    if lags:
        fig, ax = plt.subplots(figsize=(7.5, 4.0))
        todas = []
        rejilla = list(range(0, 121, 2))
        for archivo in lags:
            l = pd.read_csv(archivo).sort_values("segundo").drop_duplicates("segundo")
            ax.plot(l.segundo, l.lag, color="#c9c9c9", linewidth=1.2)
            todas.append(pd.Series(l.lag.values, index=l.segundo.values).reindex(sorted(set(l.segundo) | set(rejilla))).interpolate(method="index").reindex(rejilla))
        media = pd.concat(todas, axis=1).mean(axis=1).dropna()
        ax.plot(media.index, media.values, color=NARANJA, linewidth=2, label="Promedio de las repeticiones")
        ax.axvline(25, color=SECUNDARIO, linestyle="--", linewidth=1)
        ax.annotate("Se detiene un worker", (25, media.max() if len(media) else 0), xytext=(6, -4), textcoords="offset points",
                    color=TEXTO, fontsize=9, va="top")
        ax.set_xlabel("Segundos desde el inicio de la prueba")
        ax.set_ylabel("Mensajes pendientes en Kafka (lag)")
        ax.set_title("QAW-2 · Recuperación del consumer group tras la caída de un worker", loc="left", color=TEXTO, fontsize=12)
        ax.legend(loc="upper right")
        guardar(fig, "qaw2_lag_worker.png")
    for archivo in sorted(glob.glob(os.path.join(SALIDA, "qaw2", "qaw2verificacion_*.csv"))):
        v = dict(pd.read_csv(archivo, header=None).values)
        nombre = os.path.basename(archivo).replace(".csv", "").replace("qaw2verificacion_", "")
        anotar(dict(qaw="QAW-2", implementacion="distribuido", configuracion=nombre, metrica="filas_bd_menos_aceptados",
                    media=int(v.get("filas_en_bd", 0)) - int(v.get("aceptados_simulador", 0)), desviacion="", n=1))
        anotar(dict(qaw="QAW-2", implementacion="distribuido", configuracion=nombre, metrica="reenvios_simulador",
                    media=int(v.get("reintentos_simulador", 0)), desviacion="", n=1))


def qaw3():
    filas = []
    for archivo in glob.glob(os.path.join(SALIDA, "qaw3", "qaw3_*_latencia.csv")):
        mt = re.search(r"qaw3_(monolito|distribuido)_(base|alta)_r(\d+)_latencia", archivo)
        if not mt:
            continue
        l = pd.read_csv(archivo)
        l["impl"], l["carga"], l["rep"] = mt.group(1), mt.group(2), mt.group(3)
        filas.append(l)
    if not filas:
        return
    d = pd.concat(filas)
    m = d.groupby(["impl", "carga"]).latencia_ms.describe(percentiles=[0.5, 0.95, 0.99]).reset_index()
    for _, r in m.iterrows():
        for p in ["50%", "95%", "99%"]:
            anotar(dict(qaw="QAW-3", implementacion=r.impl, configuracion=f"carga {r.carga}", metrica=f"latencia_p{p[:-1]}_ms",
                        media=round(r[p], 0), desviacion="", n=int(r["count"])))
    por_rep = d.groupby(["impl", "carga", "rep"]).latencia_ms.agg(
        p50=lambda x: rango_cercano(x, 0.5), p95=lambda x: rango_cercano(x, 0.95)).reset_index()
    m = por_rep.groupby(["impl", "carga"])[["p50", "p95"]].median().reset_index().rename(columns={"p50": "50%", "p95": "95%"})
    fig, ax = plt.subplots(figsize=(7.5, 4.2))
    grupos = ["base", "alta"]
    ancho = 0.36
    for j, impl in enumerate(["monolito", "distribuido"]):
        xs, p95, p50 = [], [], []
        for i, carga in enumerate(grupos):
            fila = m[(m.impl == impl) & (m.carga == carga)]
            if fila.empty:
                continue
            xs.append(i + (j - 0.5) * ancho)
            p95.append(fila["95%"].iloc[0])
            p50.append(fila["50%"].iloc[0])
        ax.bar(xs, p95, width=ancho - 0.04, color=COLOR[impl], label=f"{NOMBRE[impl]} · p95")
        ax.scatter(xs, p50, color="white", edgecolor=TEXTO, zorder=3, s=40, marker=MARCA[impl])
        for x, v, mm in zip(xs, p95, p50):
            ax.annotate(f"p95 {v:,.0f} ms\np50 {mm:,.0f} ms".replace(",", "."), (x, v), xytext=(0, 4), textcoords="offset points",
                        ha="center", va="bottom", color=TEXTO, fontsize=8)
    ax.axhline(2000, color=SECUNDARIO, linestyle="--", linewidth=1)
    ax.annotate("Meta QAW-3 del prototipo: 2 s", (0.5, 2000), xytext=(0, 4), textcoords="offset points", ha="center", color=SECUNDARIO, fontsize=8, zorder=4)
    ax.set_xticks(range(len(grupos)))
    ax.set_xticklabels(["Carga base (≈670 dps)", "Carga alta (≈4.000 dps)"])
    ax.set_ylim(0, max(m["95%"].max(), 2000) * 1.3)
    ax.set_ylabel("Latencia de extremo a extremo (ms)\nmediana de las repeticiones")
    ax.set_title("QAW-3 · Del medidor a la pantalla del operador", loc="left", color=TEXTO, fontsize=12, pad=28)
    ax.legend(loc="lower left", bbox_to_anchor=(0, 1.0), ncol=2)
    ax.grid(axis="x", visible=False)
    guardar(fig, "qaw3_latencia_operador.png")


def qaw5():
    filas = []
    for archivo in glob.glob(os.path.join(SALIDA, "qaw5", "escala-*", "analisis_*.csv")):
        escala = int(re.search(r"escala-(\d+)", archivo).group(1))
        a = pd.read_csv(archivo).iloc[0]
        if a.implementacion == "monolito":
            serie, ms = "monolito", a.duracion_ms
        else:
            serie, ms = f"{int(a.workers)}w", a.duracion_master_ms
        filas.append(dict(escala=escala, serie=serie, segundos=ms / 1000, lecturas=a.lecturas))
    if not filas:
        return
    d = pd.DataFrame(filas)
    m = d.groupby(["escala", "serie"]).agg(segundos=("segundos", "mean"), sd=("segundos", "std"), lecturas=("lecturas", "max"),
                                          n=("segundos", "size")).reset_index()
    base = m[m.serie == "monolito"].set_index("escala").segundos
    m["speedup"] = m.apply(lambda r: base.get(r.escala, float("nan")) / r.segundos, axis=1)
    for _, r in m.iterrows():
        anotar(dict(qaw="QAW-5", implementacion=r.serie, configuracion=f"escala {r.escala} ({int(r.lecturas):,} lecturas)".replace(",", "."),
                    metrica="tiempo_s", media=round(r.segundos, 2), desviacion=round(r.sd if pd.notna(r.sd) else 0, 2), n=int(r.n)))
        if r.serie != "monolito":
            anotar(dict(qaw="QAW-5", implementacion=r.serie, configuracion=f"escala {r.escala}", metrica="speedup_vs_monolito",
                        media=round(r.speedup, 2), desviacion="", n=int(r.n)))
    fig, ax = plt.subplots(figsize=(7.5, 4.4))
    for serie in ["monolito", "1w", "2w", "4w"]:
        x = m[m.serie == serie].sort_values("lecturas")
        if x.empty:
            continue
        ax.plot(x.lecturas / 1e6, x.segundos, color=COLOR[serie], marker=MARCA[serie], markersize=7, linewidth=2, label=NOMBRE[serie])
        etiqueta_final(ax, x.lecturas.iloc[-1] / 1e6, x.segundos.iloc[-1], f"{x.segundos.iloc[-1]:.1f} s", COLOR[serie])
    ax.set_xlabel("Lecturas del año procesadas (millones)")
    ax.set_ylabel("Tiempo del análisis anual (s)")
    ax.set_title("QAW-5 · Tiempo del balance y ranking de sospechosos", loc="left", color=TEXTO, fontsize=12)
    ax.legend(loc="upper left")
    guardar(fig, "qaw5_tiempo.png")

    fig, ax = plt.subplots(figsize=(7.5, 4.2))
    escalas = sorted(m.escala.unique())
    ancho = 0.25
    for j, serie in enumerate(["1w", "2w", "4w"]):
        x = m[m.serie == serie].set_index("escala")
        xs = [i + (j - 1) * ancho for i, e in enumerate(escalas) if e in x.index]
        vs = [x.loc[e, "speedup"] for e in escalas if e in x.index]
        ax.bar(xs, vs, width=ancho - 0.03, color=COLOR[serie], label=NOMBRE[serie])
        for xx, v in zip(xs, vs):
            ax.annotate(f"{v:.2f}×", (xx, v), xytext=(0, 3), textcoords="offset points", ha="center", color=TEXTO, fontsize=8)
    ax.axhline(1, color=SECUNDARIO, linestyle="--", linewidth=1)
    ax.annotate("Igual al monolito", (len(escalas) - 0.5, 1), xytext=(0, 4), textcoords="offset points", ha="right", color=SECUNDARIO, fontsize=8)
    ax.set_xticks(range(len(escalas)))
    ax.set_xticklabels([f"Escala ×{e}" for e in escalas])
    ax.set_ylim(0, max(m.speedup.max(), 1) * 1.2)
    ax.set_ylabel("Speedup frente al monolito")
    ax.set_title("QAW-5 · Ganancia del Master-Worker según el volumen", loc="left", color=TEXTO, fontsize=12, pad=28)
    ax.legend(loc="lower left", bbox_to_anchor=(0, 1.0), ncol=3)
    ax.grid(axis="x", visible=False)
    guardar(fig, "qaw5_speedup.png")


def t6():
    filas = []
    for archivo in glob.glob(os.path.join(SALIDA, "t6", "t6_*_latencia.csv")):
        mt = re.search(r"t6_(monolito|distribuido)_(sin|con)_r(\d+)_latencia", archivo)
        if not mt:
            continue
        l = pd.read_csv(archivo)
        l["impl"], l["cond"], l["rep"] = mt.group(1), mt.group(2), mt.group(3)
        filas.append(l)
    if not filas:
        return
    d = pd.concat(filas)
    m = d.groupby(["impl", "cond"]).latencia_ms.describe(percentiles=[0.5, 0.95]).reset_index()
    for _, r in m.iterrows():
        anotar(dict(qaw="T6", implementacion=r.impl, configuracion=f"{r.cond} análisis anual en paralelo", metrica="latencia_p95_ms",
                    media=round(r["95%"], 0), desviacion="", n=int(r["count"])))
        anotar(dict(qaw="T6", implementacion=r.impl, configuracion=f"{r.cond} análisis anual en paralelo", metrica="latencia_p50_ms",
                    media=round(r["50%"], 0), desviacion="", n=int(r["count"])))
    m = (d.groupby(["impl", "cond", "rep"]).latencia_ms.agg(lambda x: rango_cercano(x, 0.5)).reset_index()
         .groupby(["impl", "cond"]).latencia_ms.median().reset_index().rename(columns={"latencia_ms": "95%"}))
    fig, ax = plt.subplots(figsize=(7.5, 4.2))
    ancho = 0.36
    for j, cond in enumerate(["sin", "con"]):
        xs, vs = [], []
        for i, impl in enumerate(["monolito", "distribuido"]):
            f = m[(m.impl == impl) & (m.cond == cond)]
            if f.empty:
                continue
            xs.append(i + (j - 0.5) * ancho)
            vs.append(f["95%"].iloc[0])
        ax.bar(xs, vs, width=ancho - 0.04, color=AZUL if cond == "sin" else NARANJA,
               label="Sin análisis en paralelo" if cond == "sin" else "Con análisis anual en paralelo")
        for x, v in zip(xs, vs):
            ax.annotate(f"{v:,.0f} ms".replace(",", "."), (x, v), xytext=(0, 3), textcoords="offset points", ha="center", color=TEXTO, fontsize=9)
    ax.set_xticks([0, 1])
    ax.set_xticklabels(["Monolito (polling)", "Distribuida (push)"])
    ax.set_ylim(0, m["95%"].max() * 1.25)
    ax.set_ylabel("Latencia p50 al operador (ms)\nmediana de las repeticiones")
    ax.set_title("T6 · ¿El análisis anual frena el mapa del COD?", loc="left", color=TEXTO, fontsize=12, pad=28)
    ax.legend(loc="lower left", bbox_to_anchor=(0, 1.0), ncol=2)
    ax.grid(axis="x", visible=False)
    guardar(fig, "t6_interferencia.png")


def qaw4a():
    filas = [pd.read_csv(a) for a in glob.glob(os.path.join(SALIDA, "qaw4a", "qaw4a_r*_solicitudes.csv"))]
    if not filas:
        return
    d = pd.concat(filas)
    c = d.groupby(["fase", "tipo", "estado"]).size().reset_index(name="n")
    for _, r in c.iterrows():
        anotar(dict(qaw="QAW-4a", implementacion="distribuido", configuracion=f"{r.fase} · {r.tipo}", metrica=f"respuestas_{r.estado}",
                    media=int(r.n), desviacion="", n=len(filas)))
    ok = d[(d.fase == "mixta") & (d.estado == 200)].latencia_ms
    if len(ok):
        anotar(dict(qaw="QAW-4a", implementacion="distribuido", configuracion="mixta · válidas", metrica="latencia_p95_ms",
                    media=round(ok.quantile(0.95), 0), desviacion="", n=len(ok)))
    tabla = d.groupby(["tipo", "estado"]).size().unstack(fill_value=0)
    tipos = [t for t in ["valida-regulador", "valida-ciudadana", "sin-token", "token-invalido", "rafaga-regulador"] if t in tabla.index]
    nombres = {"valida-regulador": "Regulador, token válido", "valida-ciudadana": "App ciudadana, token válido",
               "sin-token": "Sin token", "token-invalido": "Token alterado", "rafaga-regulador": "Ráfaga de un cliente (250/s)"}
    colores = {200: AGUA, 401: NARANJA, 403: AMARILLO, 429: AZUL}
    fig, ax = plt.subplots(figsize=(7.5, 0.6 * len(tipos) + 1.6))
    izquierda = [0] * len(tipos)
    for estado in [200, 401, 403, 429]:
        if estado not in tabla.columns:
            continue
        valores = [tabla.loc[t, estado] / tabla.loc[t].sum() * 100 for t in tipos]
        ax.barh(range(len(tipos)), valores, left=izquierda, color=colores[estado], height=0.55, label=f"HTTP {estado}",
                edgecolor="white", linewidth=2)
        for i, v in enumerate(valores):
            if v >= 8:
                ax.annotate(f"{v:.0f} %", (izquierda[i] + v / 2, i), ha="center", va="center", color=TEXTO, fontsize=9)
        izquierda = [a + b for a, b in zip(izquierda, valores)]
    ax.set_yticks(range(len(tipos)))
    ax.set_yticklabels([nombres[t] for t in tipos])
    ax.invert_yaxis()
    ax.set_xlim(0, 100)
    ax.set_xlabel("Respuestas (%)")
    ax.set_title("QAW-4a · Respuestas de la API según el tipo de solicitud", loc="left", color=TEXTO, fontsize=12, pad=28)
    ax.legend(loc="lower left", bbox_to_anchor=(0, 1.0), ncol=4)
    ax.grid(axis="y", visible=False)
    guardar(fig, "qaw4a_api.png")


def t1():
    filas = []
    for archivo in glob.glob(os.path.join(SALIDA, "t1", "t1_acks-*_serie.csv")):
        mt = re.search(r"t1_acks-(all|1)_r(\d+)_serie", archivo)
        s = pd.read_csv(archivo)
        if s.empty:
            continue
        s["orden"] = s.groupby("tasa_objetivo").cumcount()
        s = s[(s.orden >= 3) & (s.tasa_objetivo > 0)]
        g = s.groupby("tasa_objetivo").agg(p95=("latencia_p95_ms", "median")).reset_index()
        g["acks"] = mt.group(1)
        filas.append(g)
    if not filas:
        return
    m = pd.concat(filas).groupby(["acks", "tasa_objetivo"]).p95.mean().reset_index()
    for _, r in m.iterrows():
        anotar(dict(qaw="T1", implementacion="distribuido", configuracion=f"acks={r.acks} · {int(r.tasa_objetivo)} dps",
                    metrica="latencia_lote_p95_ms", media=round(r.p95, 1), desviacion="", n=3))
    fig, ax = plt.subplots(figsize=(7.5, 4.2))
    for acks, color, marca in [("1", AZUL, "o"), ("all", NARANJA, "s")]:
        x = m[m.acks == acks].sort_values("tasa_objetivo")
        if x.empty:
            continue
        ax.plot(x.tasa_objetivo, x.p95, color=color, marker=marca, markersize=7, linewidth=2, label=f"acks={acks}")
        etiqueta_final(ax, x.tasa_objetivo.iloc[-1], x.p95.iloc[-1], f"acks={acks} · {x.p95.iloc[-1]:.0f} ms", color)
    ax.set_xlabel("Tasa objetivo (datagramas/s)")
    ax.set_ylabel("Latencia p95 de confirmación del lote (ms)")
    ax.set_title("T1 · Costo en latencia de la entrega garantizada", loc="left", color=TEXTO, fontsize=12)
    ax.legend(loc="upper left")
    guardar(fig, "t1_acks.png")


def drenado():
    for archivo in sorted(glob.glob(os.path.join(SALIDA, "qaw1", "qaw1drenado_distribuido_r*.csv"))):
        v = dict(pd.read_csv(archivo, header=None).values)
        rep = re.search(r"_r(\d+)", archivo).group(1)
        resumen_rep = leer_resumen(os.path.join(SALIDA, "qaw1", f"qaw1_distribuido_r{rep}_resumen.csv"))
        aceptados = int(resumen_rep.get("aceptados", 0))
        segundos = 120 + int(v.get("segundos_drenado_tras_simulacion", 0))
        anotar(dict(qaw="QAW-1", implementacion="distribuido", configuracion=f"repetición {rep}", metrica="throughput_punta_a_punta_dps",
                    media=round(aceptados / segundos, 0), desviacion="", n=1))


qaw1()
drenado()
qaw2()
qaw3()
t6()
qaw4a()
t1()
qaw5()
if resumen:
    ruta = os.path.join(SALIDA, "resumen_experimentos.csv")
    pd.DataFrame(resumen).to_csv(ruta, index=False)
    print("Tabla resumen:", ruta)
else:
    print("No se encontraron resultados en", SALIDA)
