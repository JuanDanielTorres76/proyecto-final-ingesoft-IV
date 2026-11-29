"""
Generador del dataset histórico simulado (1 año) del sector piloto Smart Grid AMI.

Produce la topología (circuitos, transformadores con su macromedidor, medidores
inteligentes) y las lecturas diarias de un año con la estructura del datagrama R12:
meter_id, transformer_id, timestamp, voltage_rms, active_power, cumulative_kwh, event_code.

Incluye pérdidas técnicas, hurto continuo, conexiones ilegales, fraude intermitente,
cortes de circuito (Last Gasp), sobrecargas, caídas de tensión, alarmas de tamper falsas
y lecturas faltantes por fallas de comunicación. El archivo verdad_terreno.csv registra
qué se inyectó, para medir la precisión de la detección; los algoritmos no lo leen.

Uso: python generar_dataset.py [carpeta_salida]   (semilla fija: resultados reproducibles)
"""
import sys, os
import numpy as np
import pandas as pd

SEED = 2026
YEAR = 2025
OUT = sys.argv[1] if len(sys.argv) > 1 else "datos"
rng = np.random.default_rng(SEED)
os.makedirs(OUT, exist_ok=True)

EV_NORMAL, EV_SOBRECARGA, EV_CAIDA_TENSION, EV_LAST_GASP, EV_TAMPER, EV_RESTABLECIDO = 0, 1, 2, 3, 4, 5

# ---------------------------------------------------------------- topología
CIRCUITOS = [  # nombre, subestación, lat, lon, estrato dominante, % comercial, % industrial
    ("Ciudad Jardín", "SE Pance", 3.3570, -76.5370, 6, 0.06, 0.00),
    ("San Fernando", "SE San Fernando", 3.4320, -76.5440, 4, 0.18, 0.00),
    ("Granada", "SE Centro", 3.4580, -76.5330, 5, 0.30, 0.00),
    ("Siloé", "SE Meléndez", 3.4250, -76.5600, 1, 0.08, 0.00),
    ("Aguablanca", "SE Aguablanca", 3.4170, -76.4950, 2, 0.12, 0.02),
    ("Menga", "SE Menga", 3.4950, -76.5150, 3, 0.10, 0.12),
    ("El Ingenio", "SE Valle del Lili", 3.3870, -76.5260, 4, 0.10, 0.00),
    ("Alameda", "SE Centro", 3.4440, -76.5390, 3, 0.25, 0.03),
]
TRAFOS_POR_CIRCUITO = [10, 9, 11, 10, 11, 9, 10, 10]          # 80 transformadores
KVA = np.array([25, 37.5, 50, 75, 112.5])
KVA_P = np.array([0.15, 0.25, 0.30, 0.20, 0.10])
MEDIDORES_POR_KVA = {25: (12, 18), 37.5: (16, 24), 50: (20, 30), 75: (26, 38), 112.5: (32, 46)}

circ_rows, trafo_rows, med_rows = [], [], []
for ci, (nom, se, lat, lon, estr, pcom, pind) in enumerate(CIRCUITOS, 1):
    cid = f"C{ci:02d}"
    circ_rows.append(dict(circuit_id=cid, nombre=f"Circuito {nom}", subestacion=se, zona=nom,
                          latitud=lat, longitud=lon, estrato_predominante=estr))
    for t in range(TRAFOS_POR_CIRCUITO[ci - 1]):
        tid = f"T{ci:02d}{t + 1:03d}"
        kva = float(rng.choice(KVA, p=KVA_P))
        tlat, tlon = lat + rng.normal(0, 0.004), lon + rng.normal(0, 0.004)
        trafo_rows.append(dict(transformer_id=tid, circuit_id=cid, capacidad_kva=kva,
                               macromedidor_id=f"MAC-{tid}", latitud=round(tlat, 6), longitud=round(tlon, 6),
                               fecha_instalacion=f"{rng.integers(2008, 2023)}-{rng.integers(1, 13):02d}-01"))
        lo, hi = MEDIDORES_POR_KVA[kva]
        for m in range(rng.integers(lo, hi + 1)):
            r = rng.random()
            tipo = "industrial" if r < pind else ("comercial" if r < pind + pcom else "residencial")
            e = int(np.clip(estr + rng.choice([-1, 0, 0, 0, 1]), 1, 6)) if tipo == "residencial" else None
            med_rows.append(dict(meter_id=f"SM{len(med_rows) + 1:06d}", transformer_id=tid, circuit_id=cid,
                                 tipo_cliente=tipo, estrato=e,
                                 latitud=round(tlat + rng.normal(0, 0.0012), 6),
                                 longitud=round(tlon + rng.normal(0, 0.0012), 6)))

circ = pd.DataFrame(circ_rows); trafos = pd.DataFrame(trafo_rows); meds = pd.DataFrame(med_rows)
meds["estrato"] = meds["estrato"].astype("Int64")
NM, NT = len(meds), len(trafos)
dias = pd.date_range(f"{YEAR}-01-01", f"{YEAR}-12-31", freq="D"); ND = len(dias)
t_idx = {t: i for i, t in enumerate(trafos.transformer_id)}
m_t = meds.transformer_id.map(t_idx).to_numpy()
c_idx = {c: i for i, c in enumerate(circ.circuit_id)}
m_c = meds.circuit_id.map(c_idx).to_numpy()

# ---------------------------------------------------------------- consumo real diario (kWh)
BASE_RES = {1: 3.6, 2: 4.6, 3: 5.6, 4: 7.0, 5: 9.0, 6: 12.5}   # kWh/día por estrato (Cali)
base = np.array([
    BASE_RES[int(r.estrato)] if r.tipo_cliente == "residencial"
    else (rng.uniform(18, 45) if r.tipo_cliente == "comercial" else rng.uniform(120, 320))
    for r in meds.itertuples()])
base *= rng.lognormal(0, 0.25, NM)                                # diferencias entre hogares
doy = np.arange(ND)
estacional = 1 + 0.07 * np.sin(2 * np.pi * (doy - 170) / 365)    # meses más cálidos
estacional += np.where(dias.month == 12, 0.10, 0)                 # temporada decembrina
dow = np.asarray(dias.dayofweek)
tipo = meds.tipo_cliente.to_numpy()
semana = np.ones((NM, ND))
semana[tipo == "residencial"] *= np.where(dow >= 5, 1.10, 0.97)
semana[tipo != "residencial"] *= np.where(dow == 6, 0.45, np.where(dow == 5, 0.75, 1.08))
festivos = pd.to_datetime([f"{YEAR}-{d}" for d in ["01-01", "01-06", "03-24", "04-17", "04-18", "05-01", "06-02",
    "06-23", "06-30", "07-20", "08-07", "08-18", "10-13", "11-03", "11-17", "12-08", "12-25"]])
fest = np.asarray(dias.isin(festivos))
semana[:, fest] *= np.where(tipo == "residencial", 1.08, 0.5)[:, None]
real = base[:, None] * estacional[None, :] * semana * rng.lognormal(0, 0.12, (NM, ND))

ev = np.zeros((NM, ND), dtype=np.int8)
volt_nom = np.where(tipo == "industrial", 220.0, 120.0)

# ---------------------------------------------------------------- cortes de circuito (Last Gasp)
verdad = []
for _ in range(9):
    c = rng.integers(0, len(circ)); d = rng.integers(0, ND - 1); horas = rng.uniform(1.5, 9)
    sel = m_c == c
    real[sel, d] *= (1 - horas / 24)
    ev[sel, d] = EV_LAST_GASP
    ev[sel, d + 1] = np.where(ev[sel, d + 1] == 0, EV_RESTABLECIDO, ev[sel, d + 1])
    verdad.append(dict(tipo="corte_circuito", circuit_id=circ.circuit_id[c], transformer_id="",
                       meter_ids="", fecha_inicio=str(dias[d].date()), fecha_fin=str(dias[d].date()),
                       detalle=f"Corte de {horas:.1f} h: Last Gasp de {sel.sum()} medidores"))

# ---------------------------------------------------------------- pérdidas no técnicas
registrado = real.copy()
ilegal = np.zeros((NT, ND))
cand = rng.permutation(NT)
hurto, conexion, intermit = cand[:9], cand[9:13], cand[13:15]
for ti in hurto:                                   # bypass parcial de varios medidores
    ms = np.where(m_t == ti)[0]
    fr = rng.choice(ms, size=max(2, int(len(ms) * rng.uniform(0.12, 0.30))), replace=False)
    d0 = rng.integers(20, 200)
    for m in fr:
        dm = d0 + rng.integers(0, 40)
        registrado[m, dm:] *= rng.uniform(0.30, 0.60)
        ev[m, dm] = EV_TAMPER if rng.random() < 0.6 else ev[m, dm]   # no todo bypass dispara tamper
    verdad.append(dict(tipo="hurto_continuo", circuit_id=trafos.circuit_id[ti], transformer_id=trafos.transformer_id[ti],
                       meter_ids=" ".join(meds.meter_id[fr]), fecha_inicio=str(dias[d0].date()), fecha_fin=str(dias[-1].date()),
                       detalle=f"Bypass parcial en {len(fr)} de {len(ms)} medidores"))
for ti in conexion:                                # carga no medida conectada al trafo
    d0 = rng.integers(30, 250); kwh = rng.uniform(25, 70)
    ilegal[ti, d0:] = kwh * rng.lognormal(0, 0.15, ND - d0)
    verdad.append(dict(tipo="conexion_ilegal", circuit_id=trafos.circuit_id[ti], transformer_id=trafos.transformer_id[ti],
                       meter_ids="", fecha_inicio=str(dias[d0].date()), fecha_fin=str(dias[-1].date()),
                       detalle=f"Carga no medida de ~{kwh:.0f} kWh/día"))
for ti in intermit:                                # fraude solo en algunos meses
    ms = np.where(m_t == ti)[0]; fr = rng.choice(ms, size=max(2, len(ms) // 5), replace=False)
    meses = sorted(rng.choice(np.arange(1, 13), size=3, replace=False))
    mask = np.asarray(dias.month.isin(meses))
    registrado[np.ix_(fr, np.where(mask)[0])] *= rng.uniform(0.35, 0.55)
    verdad.append(dict(tipo="fraude_intermitente", circuit_id=trafos.circuit_id[ti], transformer_id=trafos.transformer_id[ti],
                       meter_ids=" ".join(meds.meter_id[fr]), fecha_inicio=f"meses {','.join(map(str, meses))}",
                       fecha_fin="", detalle=f"Subregistro en {len(fr)} medidores solo esos meses"))

# alarmas de tamper falsas (golpes, mantenimiento) para que la detección no sea trivial
falsas = rng.random((NM, ND)) < 0.0004
ev[falsas & (ev == 0)] = EV_TAMPER

# ---------------------------------------------------------------- caídas de tensión puntuales
sags = (rng.random((NM, ND)) < 0.003) & (ev == 0)
ev[sags] = EV_CAIDA_TENSION

# ---------------------------------------------------------------- macromedidores
real_trafo = np.zeros((NT, ND)); np.add.at(real_trafo, m_t, real)
perd_tec = rng.uniform(0.025, 0.05, NT)[:, None] * rng.lognormal(0, 0.05, (NT, ND))
macro = (real_trafo + ilegal) * (1 + perd_tec)
# kW pico estimado: carga media x factor de pico; la sobrecarga aparece en días de alta demanda
pico = macro / 24 * rng.uniform(1.5, 2.1, (NT, ND))
# Cada trafo queda dimensionado para su carga real (tamaño comercial inmediatamente superior);
# 8 trafos quedan subdimensionados por el crecimiento de la carga y se sobrecargan con frecuencia.
cap_ajuste = np.quantile(pico, 0.985, axis=1)
sub = rng.choice(NT, size=8, replace=False)
cap_ajuste[sub] = np.quantile(pico[sub], 0.88, axis=1)
TAM = np.array([25, 37.5, 50, 75, 112.5, 150, 225, 300, 400, 500])
kva_req = cap_ajuste / 0.9
idx = np.searchsorted(TAM, kva_req)
trafos["capacidad_kva"] = TAM[np.minimum(idx, len(TAM) - 1)]
cap_ajuste = np.where(np.isin(np.arange(NT), sub), cap_ajuste, trafos.capacidad_kva.to_numpy() * 0.9)
for ti in sub:
    trafos.loc[ti, "capacidad_kva"] = TAM[max(np.searchsorted(TAM, cap_ajuste[ti] / 0.9) - 1, 0)]
    cap_ajuste[ti] = trafos.capacidad_kva[ti] * 0.9
    verdad.append(dict(tipo="trafo_subdimensionado", circuit_id=trafos.circuit_id[ti], transformer_id=trafos.transformer_id[ti],
                       meter_ids="", fecha_inicio="", fecha_fin="", detalle=f"Capacidad {trafos.capacidad_kva[ti]} kVA insuficiente para su carga: sobrecargas frecuentes"))
cap = cap_ajuste[:, None]
ev_macro = np.where(pico > cap, EV_SOBRECARGA, EV_NORMAL).astype(np.int8)
for v in verdad:
    if v["tipo"] == "corte_circuito":
        d = dias.get_loc(pd.Timestamp(v["fecha_inicio"]))
        ev_macro[(trafos.circuit_id == v["circuit_id"]).to_numpy(), d] = EV_LAST_GASP

# ---------------------------------------------------------------- lecturas faltantes (comunicaciones)
falta = rng.random((NM, ND)) < 0.006
falta[ev == EV_LAST_GASP] = False                                       # Last Gasp siempre llega (Reliable Messaging)
falta_macro = rng.random((NT, ND)) < 0.002
# La lectura que abre cada mes (00:0x del día 1) siempre se conserva: el balance mensual la usa como corte.
corte = np.asarray((dias + pd.Timedelta(days=1)).day == 1)
falta[:, corte] = False; falta_macro[:, corte] = False

# ---------------------------------------------------------------- construcción de datagramas
def datagramas(ids, trafo_ids, kwh_dia, eventos, vnom, faltantes, inicial):
    n, nd = kwh_dia.shape
    acum = inicial[:, None] + np.cumsum(kwh_dia, axis=1)
    seg = rng.integers(0, 600, (n, nd))                                  # jitter de hasta 10 min tras medianoche
    ts = (dias.values[None, :] + np.timedelta64(1, "D") + seg.astype("timedelta64[s]"))
    volt = vnom[:, None] * rng.normal(1, 0.012, (n, nd))
    volt = np.where(eventos == EV_CAIDA_TENSION, vnom[:, None] * rng.uniform(0.82, 0.90, (n, nd)), volt)
    volt = np.where(eventos == EV_LAST_GASP, vnom[:, None] * rng.uniform(0.0, 0.15, (n, nd)), volt)
    pot = kwh_dia / 24 * rng.uniform(0.35, 1.9, (n, nd))
    pot = np.where(eventos == EV_LAST_GASP, 0.0, pot)
    keep = ~faltantes
    ii, jj = np.nonzero(keep)
    inicio = pd.DataFrame({"meter_id": np.asarray(ids), "transformer_id": np.asarray(trafo_ids),
        "timestamp": f"{YEAR}-01-01 00:00:00", "voltage_rms": (vnom * rng.normal(1, 0.012, n)).round(2),
        "active_power": (kwh_dia[:, 0] / 24).round(3), "cumulative_kwh": inicial.round(3), "event_code": 0})
    return pd.concat([inicio, pd.DataFrame({
        "meter_id": np.asarray(ids)[ii], "transformer_id": np.asarray(trafo_ids)[ii],
        "timestamp": pd.to_datetime(ts[ii, jj]).strftime("%Y-%m-%d %H:%M:%S"),
        "voltage_rms": volt[ii, jj].round(2), "active_power": pot[ii, jj].round(3),
        "cumulative_kwh": acum[ii, jj].round(3), "event_code": eventos[ii, jj]})], ignore_index=True)

lect = datagramas(meds.meter_id, meds.transformer_id, registrado, ev, volt_nom, falta, rng.uniform(800, 25000, NM))
lect_mac = datagramas(trafos.macromedidor_id, trafos.transformer_id, macro, ev_macro,
                      np.full(NT, 13200.0), falta_macro, rng.uniform(1e5, 9e5, NT))

# ---------------------------------------------------------------- escritura
circ.to_csv(f"{OUT}/circuitos.csv", index=False)
trafos.to_csv(f"{OUT}/transformadores.csv", index=False)
meds.to_csv(f"{OUT}/medidores.csv", index=False)
lect.sort_values(["timestamp", "meter_id"]).to_csv(f"{OUT}/lecturas_medidores_{YEAR}.csv", index=False)
lect_mac.sort_values(["timestamp", "meter_id"]).to_csv(f"{OUT}/lecturas_macromedidores_{YEAR}.csv", index=False)
pd.DataFrame(verdad).to_csv(f"{OUT}/verdad_terreno.csv", index=False)

# referencia: % de pérdidas mensual esperado por transformador (para validar implementaciones)
mes = np.asarray(dias.month)
reg_t = np.zeros((NT, ND)); np.add.at(reg_t, m_t, registrado)
ref = []
for ti in range(NT):
    for mm in range(1, 13):
        s = mes == mm; em, es = macro[ti, s].sum(), reg_t[ti, s].sum()
        ref.append(dict(transformer_id=trafos.transformer_id[ti], circuit_id=trafos.circuit_id[ti], mes=mm,
                        energia_macro_kwh=round(em, 2), energia_medidores_kwh=round(es, 2),
                        perdida_kwh=round(em - es, 2), perdida_pct=round((em - es) / em * 100, 2)))
pd.DataFrame(ref).to_csv(f"{OUT}/referencia_balance_mensual.csv", index=False)

# Copia para abrir en Excel con configuración regional de Colombia: separador ";" y coma decimal.
# Los CSV de arriba (coma y punto) son los que leen el simulador, el monolito y la arquitectura distribuida.
os.makedirs(f"{OUT}/excel", exist_ok=True)
for nombre in ["circuitos", "transformadores", "medidores", f"lecturas_medidores_{YEAR}",
               f"lecturas_macromedidores_{YEAR}", "referencia_balance_mensual", "verdad_terreno"]:
    pd.read_csv(f"{OUT}/{nombre}.csv", dtype=str, keep_default_na=False).to_csv(
        f"{OUT}/excel/{nombre}.csv", sep=";", index=False, encoding="utf-8-sig")
for nombre in ["transformadores", "medidores", f"lecturas_medidores_{YEAR}", f"lecturas_macromedidores_{YEAR}",
               "referencia_balance_mensual", "circuitos"]:
    f = f"{OUT}/excel/{nombre}.csv"
    df = pd.read_csv(f, sep=";", dtype=str, keep_default_na=False, encoding="utf-8-sig")
    for col in df.columns:
        if col not in ("meter_id", "transformer_id", "circuit_id", "macromedidor_id", "timestamp", "fecha_instalacion"):
            df[col] = df[col].str.replace(".", ",", regex=False)
    df.to_csv(f, sep=";", index=False, encoding="utf-8-sig")

print(f"circuitos={len(circ)} transformadores={NT} medidores={NM}")
print(f"lecturas medidores={len(lect):,} macromedidores={len(lect_mac):,}")
print("eventos macro: sobrecarga=", int((lect_mac.event_code == 1).sum()))
print(f"eventos: " + ", ".join(f"{k}={int((lect.event_code == k).sum())}" for k in range(6)))
