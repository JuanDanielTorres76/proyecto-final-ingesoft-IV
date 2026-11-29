# Dataset histórico simulado · Sector piloto Smart Grid AMI (año 2025)

Generado con `generar_dataset.py` (semilla fija 2026: siempre produce los mismos datos).

```bash
python3 src/simulador-ami/dataset/generar_dataset.py datos
```

## Volumen

| Elemento | Cantidad |
|---|---|
| Circuitos | 8 (zonas de Cali) |
| Transformadores, cada uno con su macromedidor | 80 |
| Medidores inteligentes | 2.020 (residenciales por estrato, comerciales e industriales) |
| Lecturas de medidores | ≈735.000 (una diaria por medidor, más la lectura inicial del año) |
| Lecturas de macromedidores | ≈29.000 |

## Archivos

| Archivo | Contenido |
|---|---|
| `circuitos.csv` | circuit_id, nombre, subestación, zona, coordenadas, estrato predominante |
| `transformadores.csv` | transformer_id, circuit_id, capacidad_kva, macromedidor_id, coordenadas, fecha de instalación |
| `medidores.csv` | meter_id, transformer_id, circuit_id, tipo_cliente, estrato, coordenadas |
| `lecturas_medidores_2025.csv` | Datagramas R12 de los medidores inteligentes |
| `lecturas_macromedidores_2025.csv` | Datagramas R12 de los macromedidores (meter_id = macromedidor_id) |
| `referencia_balance_mensual.csv` | Balance esperado por transformador y mes, para verificar que el monolito y la arquitectura distribuida calculen lo mismo |
| `verdad_terreno.csv` | Anomalías inyectadas. Solo para medir la precisión de la detección: ninguna implementación debe leerlo |

## Abrir los datos en Excel

La carpeta `datos/excel/` tiene una copia de cada archivo con separador `;` y coma decimal, que Excel en español abre directamente en columnas. Los archivos de `datos/` (separador `,` y punto decimal) son los que leen los programas; no se deben abrir y guardar desde Excel.

## Estructura del datagrama (R12)

`meter_id, transformer_id, timestamp (YYYY-MM-DD HH24:MI:SS), voltage_rms (V), active_power (kW), cumulative_kwh (kWh), event_code`

| event_code | Significado |
|---|---|
| 0 | Normal |
| 1 | Sobrecarga (macromedidor) |
| 2 | Caída de tensión |
| 3 | Last Gasp (corte de energía) |
| 4 | Tamper / sospecha de fraude |
| 5 | Restablecimiento tras corte |

## Qué contiene para parecerse a la realidad

- Consumo por tipo de cliente y estrato, con variación estacional, fines de semana, festivos de Colombia y temporada decembrina.
- Pérdidas técnicas de 2,5 % a 5 % en cada transformador.
- Pérdidas no técnicas: hurto continuo (bypass parcial de medidores), conexiones ilegales sin medidor y fraude intermitente en algunos meses.
- Cortes de circuito completos con Last Gasp de todos sus medidores.
- Transformadores subdimensionados con sobrecargas frecuentes.
- Caídas de tensión puntuales y alarmas de tamper falsas, para que detectar fraude no sea trivial.
- Lecturas faltantes por fallas de comunicación (≈0,6 %). Las lecturas que abren cada mes siempre están, porque el balance las usa como corte.

## Cómo se calcula el balance mensual

Energía del mes de un medidor = `cumulative_kwh` de la lectura del día 1 del mes siguiente − `cumulative_kwh` de la lectura del día 1 del mes.

Pérdida(Tk, mes) = E_macromedidor(Tk, mes) − Σ E_medidores(Tk, mes) · %Pérdidas = Pérdida / E_macromedidor × 100.
