# Proyecto Final · Smart Grid AMI

Ingeniería de Software IV (09775) · Universidad Icesi · 2026-2

Arquitectura distribuida, patrones y simulación para la operación, telemetría masiva y balance energético de una red eléctrica inteligente (AMI).

## Estructura

| Carpeta | Contenido |
|---|---|
| `docs/` | Informe de arquitectura (PDF) y registro de prompts de IA |
| `docs/diagramas/` | Diagramas UML 2.5 exportados en alta resolución |
| `model/` | Archivo fuente de Visual Paradigm (`.vpp`) |
| `src/monolito-base/` | Implementación monolítica de línea base |
| `src/arquitectura-distribuida/` | Implementación distribuida refinada con patrones |
| `src/simulador-ami/` | Simulador concurrente de medidores, macromedidores y terminales de campo |
| `datos/` | Dataset anual simulado (no se versiona) |

## Requisitos

Java 17, Gradle, ZeroC ICE 3.7 (`slice2java` en el PATH) y Docker. El runtime de ICE está en `lib/ice-3.7.11.jar`.

## Compilar

```bash
gradle build
```

Genera el código de los contratos Slice (`src/contratos/slice`) y deja los ejecutables en `build/jars/`.

## Dataset anual

```bash
python3 src/simulador-ami/dataset/generar_dataset.py datos
```

## Simulador AMI

Emite datagramas R12 por la interfaz ICE `IngestaAMI` hacia el monolito o hacia la arquitectura distribuida; solo cambia `--endpoint`.

```bash
java -jar build/jars/simulador-ami.jar --escenario normal --medidores 20000 --duracion 120
java -jar build/jars/simulador-ami.jar --escenario last-gasp --medidores 20000 --circuito-corte C03 --inicio-corte 30
java -jar build/jars/simulador-ami.jar --escenario rampa --medidores 20000 --rampa 1000,2000,4000,8000,16000 --duracion-etapa 30
java -jar build/jars/simulador-ami.jar --escenario falla-red --falla-red 20:30 --confiable true
```

| Parámetro | Valor por defecto | Uso |
|---|---|---|
| `--endpoint` | `IngestaAMI:tcp -h localhost -p 10000` | Implementación que recibe los datagramas |
| `--escenario` | `normal` | `normal`, `last-gasp`, `rampa` o `falla-red` |
| `--medidores` | los 2.020 del dataset | Cantidad de medidores simulados sobre la topología real |
| `--periodo` | `30` | Segundos entre lecturas de cada medidor |
| `--duracion` | `60` | Segundos de generación |
| `--confiable` | `true` | Buffer store-and-forward con reintentos (Reliable Messaging); `false` envía sin garantía |
| `--falla-red` | vacío | Ventana `inicio:duracion` en segundos en que la red de campo está caída |
| `--url-reportes` | vacío | URL HTTP para los reportes de las terminales de campo |
| `--etiqueta` | escenario y hora | Nombre de los archivos de resultados |

Cada ejecución deja en `resultados/` un `_resumen.csv` (Success Rate, Missing Rate, throughput y latencias) y un `_serie.csv` con las métricas segundo a segundo.
