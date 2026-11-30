# Proyecto Final · Smart Grid AMI

Ingeniería de Software IV (09775) · Universidad Icesi · 2026-2

Arquitectura distribuida, patrones y simulación para la operación, telemetría masiva y balance energético de una red eléctrica inteligente (AMI).

## Estructura

| Carpeta | Contenido |
|---|---|
| `docs/` | Informe de arquitectura (PDF y Word), registro de prompts de IA (Anexo IAG), matriz de drivers, escenarios QAW y fichas de patrones |
| `docs/diagramas/` | Diagramas UML 2.5 exportados en alta resolución |
| `model/` | Archivo fuente de Visual Paradigm (`.vpp`) |
| `src/monolito-base/` | Implementación monolítica de línea base |
| `src/arquitectura-distribuida/` | Implementación distribuida refinada con patrones |
| `src/simulador-ami/` | Simulador concurrente de medidores, macromedidores y terminales de campo |
| `resultados/experimentos/` | Resultados de la batería experimental (CSV, bitácora y gráficas) |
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
python3 src/simulador-ami/dataset/generar_dataset.py --escala 5
python3 src/simulador-ami/dataset/generar_dataset.py --escala 10
```

La escala 1 es el dataset base (2.020 medidores, ≈0,76 millones de lecturas). Las escalas 5 y 10 se usan solo en el experimento de volumen del análisis anual y quedan en `datos/escala-5` y `datos/escala-10`; se cargan con `--datos-servidor /datos/escala-5`.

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

## Monolito base

Un solo proceso: recibe por ICE (`IngestaAMI`, puerto 10000), persiste en PostgreSQL de forma síncrona, actualiza el estado de la red en memoria y sirve el dashboard por HTTP (puerto 8080), que consulta el estado cada 2 s.

```bash
docker compose -f src/monolito-base/docker-compose.yml up -d bd-monolito
java -jar build/jars/monolito-base.jar cargar-historico
java -jar build/jars/monolito-base.jar analisis-anual --anio 2025
java -jar build/jars/monolito-base.jar servidor
```

Con el monolito corriendo, en otra terminal:

```bash
java -jar build/jars/simulador-ami.jar --escenario last-gasp --medidores 20000 --url-reportes http://localhost:8080/api/reportes
```

El dashboard queda en http://localhost:8080. El análisis anual deja su tiempo, CPU y memoria en `resultados/analisis_monolito_*.csv`.

| Comando | Qué hace |
|---|---|
| `cargar-historico` | Carga la topología y el año de lecturas desde `datos/` (COPY dentro del contenedor de la base de datos) |
| `analisis-anual` | En un solo hilo: balance y % de pérdidas por transformador y mes (críticos sobre `--umbral-critico`, 7 % por defecto) y ranking de medidores sospechosos a partir de su consumo diario frente a sus vecinos del mismo transformador |
| `servidor` | Ingesta ICE, estado de la red y dashboard |

Para correr el monolito también en contenedor: `docker compose --profile contenedor up -d --build` desde `src/monolito-base`.

## Arquitectura distribuida

Kafka en KRaft (3 brokers, réplica ×3), PostgreSQL 16 + TimescaleDB (primaria y réplica), Keycloak, dos gateways de ingesta ICE, workers de procesamiento en un consumer group, Master y Workers de analítica sobre ICE, Servidor COD (Spring Boot, MVC + Observer por WebSocket) y API Gateway (Spring Boot + Spring Security).

```bash
gradle build
docker compose -f src/arquitectura-distribuida/docker-compose.yml up -d --build
java -jar build/jars/analitica-master.jar cargar-historico
```

| Servicio | Acceso |
|---|---|
| Ingesta ICE | `IngestaAMI:tcp -h localhost -p 10001:tcp -h localhost -p 10002` |
| Dashboard del COD | http://localhost:8081/?operador=op03 (consola de pérdidas en `/perdidas.html`) |
| API de calidad | http://localhost:8082/v1 (token de Keycloak; `/v1/estado` muestra rechazos y aciertos de la caché) |
| Keycloak | http://localhost:8180 (admin / admin) |
| Master de analítica | `ConsultaPerdidas:tcp -h localhost -p 10200` |
| Base de datos primaria / réplica | localhost:5434 / localhost:5435 |

Simulador contra la arquitectura distribuida, con las terminales de campo autenticadas:

```bash
java -jar build/jars/simulador-ami.jar --endpoint "IngestaAMI:tcp -h localhost -p 10001:tcp -h localhost -p 10002" --escenario last-gasp --medidores 20000 --url-reportes http://localhost:8082/v1/reportes --token-url http://localhost:8180/realms/smartgrid/protocol/openid-connect/token
```

Análisis anual con Master-Worker (escalar los workers cambia el paralelismo):

```bash
docker compose -f src/arquitectura-distribuida/docker-compose.yml up -d --scale analitica-worker=4
java -jar build/jars/analitica-master.jar cierre --anio 2025
```

Consulta externa con token:

```bash
TOKEN=$(curl -s -d grant_type=client_credentials -d client_id=regulador-creg -d client_secret=regulador-secreto http://localhost:8180/realms/smartgrid/protocol/openid-connect/token | python3 -c "import sys,json;print(json.load(sys.stdin)['access_token'])")
curl -H "Authorization: Bearer $TOKEN" http://localhost:8082/v1/calidad/C03
```

## Validación experimental

Requisitos: las dos composiciones construidas (`gradle build` y las imágenes de Docker), Python 3 con `numpy`, `pandas`, `openpyxl` y `matplotlib`, y `nc`.

```bash
python3 -m venv .venv && .venv/bin/pip install numpy pandas openpyxl matplotlib
chmod +x src/simulador-ami/experimentos/ejecutar.sh
./src/simulador-ami/experimentos/ejecutar.sh qaw1 monolito
./src/simulador-ami/experimentos/ejecutar.sh tiempo-real
./src/simulador-ami/experimentos/ejecutar.sh qaw5
./src/simulador-ami/experimentos/ejecutar.sh todo
./src/simulador-ami/experimentos/ejecutar.sh faltante
.venv/bin/python3 src/simulador-ami/experimentos/graficas.py resultados/experimentos
```

| Prueba | Qué mide | Configuraciones |
|---|---|---|
| QAW-1 | Throughput y latencia p95 de ingesta | Rampa 2.000 a 64.000 datagramas/s |
| QAW-2 | Missing Rate ante fallas | Red caída 30 s con y sin Reliable Messaging, caída del proceso o de un worker |
| QAW-3 | Latencia medidor → pantalla del operador | Polling del monolito vs WebSocket del COD, carga base y alta |
| QAW-5 | Tiempo del balance anual y speedup | Escalas ×1, ×5 y ×10 del dataset, monolito vs 1, 2 y 4 workers |
| T6 | Latencia al operador con el análisis anual en paralelo | Con y sin análisis, en ambas arquitecturas |
| QAW-4a | Respuestas y latencia de la API externa | 200 solicitudes/s mixtas (válidas, sin token, token alterado) y ráfaga de 250/s de un cliente |
| T1 | Costo en latencia de la entrega garantizada | Ingesta con acks=all frente a acks=1 |

Variables: `REPETICIONES` (3), `MEDIDORES` (20000), `RAMPA` ("2000,4000,8000,16000,32000,64000"), `ESCALAS` ("1 5 10"), `WORKERS` ("1 2 4"). Resultados en `resultados/experimentos/` y gráficas en `resultados/experimentos/graficas/`.

Antes de medir QAW-5, el script crea el índice cubriente `ix_lecturas_trafo_cubre` y ejecuta `VACUUM (ANALYZE)` sobre las lecturas, y espera a que la réplica alcance a la primaria. El modo `faltante` repite solo QAW-4a y QAW-5.

La API de calidad aplica Cache-Aside sobre los índices por circuito y año (`ConsultaCalidadCache`, 5 minutos, variable `CACHE_CALIDAD_SEGUNDOS`) y responde 503 con `Retry-After` cuando no consigue conexión a la réplica en 2 s (`ManejadorErrores`).

## Demo

```bash
./src/simulador-ami/experimentos/demo.sh preparar
./src/simulador-ami/experimentos/demo.sh corte
./src/simulador-ami/experimentos/demo.sh worker
./src/simulador-ami/experimentos/demo.sh api
```

| Paso | Qué muestra |
|---|---|
| `preparar` | Levanta la arquitectura distribuida, carga el dataset si hace falta y espera a Keycloak |
| `corte` | Last Gasp en el circuito C03: el mapa del operador op03 lo recibe por WebSocket sin recargar |
| `worker` | Se detiene un nodo de procesamiento en plena carga y al final los aceptados coinciden con las filas en la base de datos |
| `api` | 401 sin token o con token alterado, 200 con token válido, 429 ante una ráfaga y aciertos de la caché |

