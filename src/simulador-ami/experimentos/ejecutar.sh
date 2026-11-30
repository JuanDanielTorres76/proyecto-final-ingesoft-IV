#!/bin/bash
set -u

RAIZ="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$RAIZ" || exit 1

REPETICIONES="${REPETICIONES:-3}"
SALIDA="${SALIDA:-resultados/experimentos}"
MEDIDORES="${MEDIDORES:-20000}"
PY="python3"
[ -x .venv/bin/python3 ] && PY=".venv/bin/python3"
RAMPA="${RAMPA:-2000,4000,8000,16000,32000,64000}"
mkdir -p "$SALIDA"

MONO="docker compose -f src/monolito-base/docker-compose.yml --profile contenedor"
DIST="docker compose -f src/arquitectura-distribuida/docker-compose.yml"
SIM="java -jar build/jars/simulador-ami.jar"
SONDA="java -cp build/jars/simulador-ami.jar co.edu.icesi.smartgrid.simulador.SondaLatencia"
MASTER="java -jar build/jars/analitica-master.jar"
CARGA_API="java -cp build/jars/simulador-ami.jar co.edu.icesi.smartgrid.simulador.CargaApi"

EP_MONO="IngestaAMI:tcp -h localhost -p 10000"
EP_DIST="IngestaAMI:tcp -h localhost -p 10001:tcp -h localhost -p 10002"

registrar() {
    echo "[$(date '+%H:%M:%S')] $*" | tee -a "$SALIDA/bitacora.txt"
}

esperar_puerto() {
    local puerto=$1 limite=$((SECONDS + ${2:-600}))
    until nc -z localhost "$puerto" >/dev/null 2>&1; do
        if [ $SECONDS -gt $limite ]; then
            registrar "El puerto $puerto no respondió"
            return 1
        fi
        sleep 2
    done
}

endpoint() {
    if [ "$1" = "monolito" ]; then echo "$EP_MONO"; else echo "$EP_DIST"; fi
}

ruta_datos() {
    if [ "$1" = "1" ]; then echo "/datos"; else echo "/datos/escala-$1"; fi
}

preparar_dataset() {
    local escala=$1
    if ! $PY -c "import numpy, pandas" >/dev/null 2>&1; then
        registrar "Falta numpy o pandas para generar el dataset: python3 -m venv .venv && .venv/bin/pip install numpy pandas openpyxl matplotlib"
        return 1
    fi
    if [ "$escala" = "1" ]; then
        [ -f datos/lecturas_medidores_2025.csv ] || $PY src/simulador-ami/dataset/generar_dataset.py datos
    else
        [ -f "datos/escala-$escala/lecturas_medidores_2025.csv" ] || $PY src/simulador-ami/dataset/generar_dataset.py --escala "$escala"
        [ -f "datos/escala-$escala/lecturas_medidores_2025.csv" ] || return 1
    fi
}

levantar_monolito() {
    registrar "Deteniendo la arquitectura distribuida y levantando el monolito"
    $DIST stop >/dev/null 2>&1
    $MONO up -d --build >/dev/null || { $MONO down --remove-orphans >/dev/null 2>&1; $MONO up -d --build >/dev/null; } || return 1
    esperar_puerto 10000 && esperar_puerto 8080
}

levantar_distribuido() {
    registrar "Deteniendo el monolito y levantando la arquitectura distribuida"
    $MONO stop >/dev/null 2>&1
    $DIST up -d --build >/dev/null || { $DIST down --remove-orphans >/dev/null 2>&1; $DIST up -d --build >/dev/null; } || return 1
    esperar_puerto 10001 && esperar_puerto 10002 && esperar_puerto 8081 && esperar_puerto 10200
}

cargar_monolito() {
    local escala=$1
    registrar "Cargando el dataset escala $escala en el monolito"
    $MONO run --rm monolito cargar-historico --jdbc jdbc:postgresql://bd-monolito:5432/smartgrid --datos-servidor "$(ruta_datos "$escala")" | tee -a "$SALIDA/bitacora.txt"
    optimizar_bd monolito
    $MONO restart monolito >/dev/null
    esperar_puerto 10000 && esperar_puerto 8080
}

cargar_distribuido() {
    local escala=$1
    registrar "Cargando el dataset escala $escala en la arquitectura distribuida"
    esperar_lag
    $MASTER cargar-historico --datos-servidor "$(ruta_datos "$escala")" | tee -a "$SALIDA/bitacora.txt"
    optimizar_bd distribuido
    $DIST restart procesamiento cod >/dev/null
    esperar_puerto 8081
    sleep 15
}

optimizar_bd() {
    local cmd servicio
    if [ "$1" = "monolito" ]; then cmd="$MONO"; servicio="bd-monolito"; else cmd="$DIST"; servicio="bd-primaria"; fi
    registrar "Índice cubriente y estadísticas de lecturas en $1"
    $cmd exec -T "$servicio" psql -U smartgrid -d smartgrid -q \
        -c "CREATE INDEX IF NOT EXISTS ix_lecturas_trafo_cubre ON lecturas (transformer_id, ts) INCLUDE (meter_id, cumulative_kwh, event_code)" \
        -c "DROP INDEX IF EXISTS ix_lecturas_trafo_ts" \
        -c "VACUUM (ANALYZE) lecturas" >/dev/null
    [ "$1" = "distribuido" ] && esperar_replica
}

esperar_replica() {
    local lsn al_dia limite=$((SECONDS + 1800))
    lsn=$($DIST exec -T bd-primaria psql -U smartgrid -d smartgrid -tAc "SELECT pg_current_wal_lsn()" | tr -d '[:space:]')
    while true; do
        al_dia=$($DIST exec -T bd-replica psql -U smartgrid -d smartgrid -tAc "SELECT pg_last_wal_replay_lsn() >= '$lsn'::pg_lsn" | tr -d '[:space:]')
        [ "$al_dia" = "t" ] && break
        if [ $SECONDS -gt $limite ]; then
            registrar "La réplica no alcanzó a la primaria en 30 min; se continúa"
            return
        fi
        sleep 5
    done
    registrar "Réplica al día con la primaria"
}

transformadores_cargados() {
    local cmd servicio
    if [ "$1" = "monolito" ]; then cmd="$MONO"; servicio="bd-monolito"; else cmd="$DIST"; servicio="bd-primaria"; fi
    $cmd exec -T "$servicio" psql -U smartgrid -d smartgrid -tAc "SELECT count(*) FROM transformadores" 2>/dev/null | tr -d '[:space:]'
}

asegurar_datos() {
    local n
    n=$(transformadores_cargados "$1")
    if [ -z "$n" ] || [ "$n" = "0" ]; then
        registrar "La base de datos de $1 no tiene topología cargada"
        preparar_dataset 1
        "cargar_$1" 1
    else
        registrar "La base de datos de $1 ya tiene $n transformadores"
    fi
}

mostrar_resumen() {
    [ -f "$1" ] || return 0
    awk -F, '$1=="generados"||$1=="aceptados"||$1=="rechazados"||$1=="missing_rate_pct"||$1=="throughput_promedio_dps"||$1=="latencia_lote_p95_ms"{printf "%s=%s  ", $1, $2} END{print ""}' "$1" | tee -a "$SALIDA/bitacora.txt"
}

limpiar_buffer() {
    rm -rf "$SALIDA"/*/buffer
}

limpiar_lecturas() {
    local cmd servicio
    if [ "$1" = "monolito" ]; then cmd="$MONO"; servicio="bd-monolito"; else cmd="$DIST"; servicio="bd-primaria"; fi
    $cmd exec -T "$servicio" psql -U smartgrid -d smartgrid -qtA \
        -c "SELECT count(*) FROM drop_chunks('lecturas', newer_than => TIMESTAMP '2026-01-01')" \
        -c "DELETE FROM alarmas WHERE ts >= TIMESTAMP '2026-01-01'" \
        -c "CHECKPOINT" >/dev/null 2>&1
    registrar "Lecturas en vivo eliminadas en $1; la base de datos vuelve al dataset histórico"
}

qaw1() {
    local impl=$1 dir="$SALIDA/qaw1"
    mkdir -p "$dir"
    for r in $(seq 1 "$REPETICIONES"); do
        limpiar_lecturas "$impl"
        registrar "QAW-1 rampa · $impl · repetición $r"
        local pid_lag=""
        if [ "$impl" = "distribuido" ]; then
            esperar_lag
            monitorear_lag "$dir/qaw1lag_distribuido_r$r.csv" 3600 &
            pid_lag=$!
        fi
        $SIM --endpoint "$(endpoint "$impl")" --escenario rampa --medidores "$MEDIDORES" \
            --rampa "$RAMPA" --duracion-etapa 20 --drenado 60 \
            --etiqueta "qaw1_${impl}_r$r" --salida "$dir" | tail -1 | tee -a "$SALIDA/bitacora.txt"
        mostrar_resumen "$dir/qaw1_${impl}_r${r}_resumen.csv"
        if [ "$impl" = "distribuido" ]; then
            esperar_lag
            kill "$pid_lag" 2>/dev/null
            echo "segundos_drenado_tras_simulacion,$DRENADO" > "$dir/qaw1drenado_distribuido_r$r.csv"
        fi
        limpiar_buffer
        sleep 10
    done
}

monitorear_lag() {
    local archivo=$1 duracion=$2 inicio=$SECONDS
    echo "segundo,lag" > "$archivo"
    while [ $((SECONDS - inicio)) -lt "$duracion" ]; do
        local lag
        lag=$($DIST exec -T kafka-1 /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka-1:9092 \
            --describe --group procesamiento 2>/dev/null | awk '$2=="telemetria" && $6 ~ /^[0-9]+$/ {s+=$6} END {print s+0}')
        echo "$((SECONDS - inicio)),$lag" >> "$archivo"
        sleep 2
    done
}

lag_actual() {
    $DIST exec -T kafka-1 /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka-1:9092 \
        --describe --group procesamiento 2>/dev/null | awk '$2=="telemetria" && $6 ~ /^[0-9]+$/ {s+=$6} END {print s+0}'
}

esperar_lag() {
    local limite=$((SECONDS + ${1:-1800})) inicio=$SECONDS lag
    lag=$(lag_actual)
    while [ "${lag:-0}" -gt 1000 ]; do
        if [ $SECONDS -gt $limite ]; then
            registrar "Kafka sigue con $lag mensajes pendientes; se continúa"
            break
        fi
        sleep 5
        lag=$(lag_actual)
    done
    DRENADO=$((SECONDS - inicio))
    registrar "Kafka sin pendientes de procesamiento (esperó $DRENADO s)"
}

filas_desde() {
    $DIST exec -T bd-primaria psql -U smartgrid -d smartgrid -tAc "SELECT count(*) FROM lecturas WHERE ts >= '$1'"
}

verificar_bd() {
    local dir=$1 etiqueta=$2 desde=$3 salida=$4 aceptados reintentos filas
    aceptados=$(grep '^aceptados,' "$dir/${etiqueta}_resumen.csv" | cut -d, -f2)
    reintentos=$(grep '^reintentos,' "$dir/${etiqueta}_resumen.csv" | cut -d, -f2)
    filas=$(filas_desde "$desde" | tr -d ' ')
    {
        echo "aceptados_simulador,$aceptados"
        echo "reintentos_simulador,$reintentos"
        echo "filas_en_bd,$filas"
    } > "$dir/$salida.csv"
    registrar "Verificación $etiqueta: $aceptados aceptados, $reintentos reenvíos, $filas filas en la base de datos"
}

qaw2() {
    local impl=$1 dir="$SALIDA/qaw2"
    mkdir -p "$dir"
    for r in $(seq 1 "$REPETICIONES"); do
        [ "$impl" = "distribuido" ] && esperar_lag
        limpiar_lecturas "$impl"
        if [ "$impl" = "monolito" ]; then
            registrar "QAW-2 red caída 30 s · monolito sin Reliable Messaging · repetición $r"
            $SIM --endpoint "$EP_MONO" --escenario falla-red --falla-red 20:30 --duracion 80 --periodo 10 \
                --medidores "$MEDIDORES" --confiable false --etiqueta "qaw2red_monolito-sinRM_r$r" --salida "$dir" | tail -1 | tee -a "$SALIDA/bitacora.txt"
            mostrar_resumen "$dir/qaw2red_monolito-sinRM_r${r}_resumen.csv"

            registrar "QAW-2 caída del proceso · monolito · repetición $r"
            $SIM --endpoint "$EP_MONO" --escenario normal --duracion 90 --periodo 10 --medidores "$MEDIDORES" \
                --confiable false --etiqueta "qaw2caida_monolito_r$r" --salida "$dir" > "$dir/qaw2caida_monolito_r$r.log" &
            local pid=$!
            sleep 25
            $MONO kill monolito >/dev/null
            registrar "Monolito detenido en el segundo 25"
            sleep 30
            $MONO start monolito >/dev/null
            registrar "Monolito reiniciado en el segundo 55"
            wait $pid
            tail -1 "$dir/qaw2caida_monolito_r$r.log" | tee -a "$SALIDA/bitacora.txt"
            mostrar_resumen "$dir/qaw2caida_monolito_r${r}_resumen.csv"
        else
            for rm_modo in false true; do
                local nombre="distribuido-sinRM"
                [ "$rm_modo" = "true" ] && nombre="distribuido-conRM"
                registrar "QAW-2 red caída 30 s · $nombre · repetición $r"
                local desde_red
                desde_red=$(date '+%Y-%m-%d %H:%M:%S')
                $SIM --endpoint "$EP_DIST" --escenario falla-red --falla-red 20:30 --duracion 80 --periodo 10 \
                    --medidores "$MEDIDORES" --confiable "$rm_modo" --drenado 60 --etiqueta "qaw2red_${nombre}_r$r" --salida "$dir" | tail -1 | tee -a "$SALIDA/bitacora.txt"
                mostrar_resumen "$dir/qaw2red_${nombre}_r${r}_resumen.csv"
                esperar_lag
                verificar_bd "$dir" "qaw2red_${nombre}_r$r" "$desde_red" "qaw2verificacion_${nombre}_r$r"
                limpiar_buffer
            done

            limpiar_lecturas "$impl"
            registrar "QAW-2 caída de un worker de procesamiento · repetición $r"
            local desde
            desde=$(date '+%Y-%m-%d %H:%M:%S')
            $SIM --endpoint "$EP_DIST" --escenario normal --duracion 90 --periodo 10 --medidores "$MEDIDORES" \
                --confiable true --drenado 60 --etiqueta "qaw2caida_distribuido_r$r" --salida "$dir" > "$dir/qaw2caida_distribuido_r$r.log" &
            local pid=$!
            monitorear_lag "$dir/qaw2lag_distribuido_r$r.csv" 120 &
            local pid_lag=$!
            sleep 25
            local victima
            victima=$($DIST ps -q procesamiento | head -1)
            docker kill "$victima" >/dev/null
            registrar "Worker de procesamiento detenido en el segundo 25 ($victima)"
            wait $pid
            wait $pid_lag
            $DIST up -d procesamiento >/dev/null
            mostrar_resumen "$dir/qaw2caida_distribuido_r${r}_resumen.csv"
            esperar_lag
            verificar_bd "$dir" "qaw2caida_distribuido_r$r" "$desde" "qaw2verificacion_caida-worker_r$r"
            limpiar_buffer
        fi
        sleep 10
    done
}

qaw3() {
    local impl=$1 dir="$SALIDA/qaw3"
    mkdir -p "$dir"
    for carga in base alta; do
        local periodo=30
        [ "$carga" = "alta" ] && periodo=5
        for r in $(seq 1 "$REPETICIONES"); do
            [ "$impl" = "distribuido" ] && esperar_lag
            local desde
            desde=$(date -u +%Y-%m-%dT%H:%M:%SZ)
            limpiar_lecturas "$impl"
            registrar "QAW-3 latencia al operador · $impl · carga $carga · repetición $r"
            if [ "$impl" = "monolito" ]; then
                $SONDA --modo polling --url http://localhost:8080/api/estado --intervalo 2000 --duracion 80 \
                    --etiqueta "qaw3_${impl}_${carga}_r$r" --salida "$dir" > "$dir/qaw3_${impl}_${carga}_r$r.log" &
            else
                $SONDA --modo websocket --url ws://localhost:8081/ws --operador todos --duracion 80 \
                    --etiqueta "qaw3_${impl}_${carga}_r$r" --salida "$dir" > "$dir/qaw3_${impl}_${carga}_r$r.log" &
            fi
            local pid=$!
            sleep 3
            $SIM --endpoint "$(endpoint "$impl")" --escenario last-gasp --medidores "$MEDIDORES" --periodo "$periodo" \
                --duracion 60 --inicio-corte 15 --duracion-corte 25 --etiqueta "qaw3sim_${impl}_${carga}_r$r" --salida "$dir" | tail -1 >> "$SALIDA/bitacora.txt"
            wait $pid
            tail -1 "$dir/qaw3_${impl}_${carga}_r$r.log" | tee -a "$SALIDA/bitacora.txt"
            [ "$impl" = "distribuido" ] && logs_procesamiento "$desde" "$dir/qaw3_${impl}_${carga}_r${r}_procesamiento.log"
            limpiar_buffer
            sleep 10
        done
    done
}

logs_procesamiento() {
    local desde=$1 archivo=$2
    $DIST logs --no-log-prefix --since "$desde" procesamiento 2>/dev/null | grep "polls_10s" > "$archivo"
    awk '{for (i = 1; i <= NF; i++) { split($i, kv, "="); if (kv[1] == "polls_10s" && kv[2] > 0) { n++; for (j = 1; j <= NF; j++) { split($j, c, "="); s[c[1]] += c[2]; if (c[1] == "edad_max_ms" && c[2] > m) m = c[2] } } } }
        END { if (n) printf "Procesamiento: ventanas=%d registros_por_poll=%.0f ms_persistir=%.0f ms_publicar=%.0f ms_flush=%.0f ms_commit=%.0f edad_max_ms=%d\n", n, s["registros_por_poll"]/n, s["ms_persistir"]/n, s["ms_publicar"]/n, s["ms_flush"]/n, s["ms_commit"]/n, m }' "$archivo" | tee -a "$SALIDA/bitacora.txt"
}

esperar_token() {
    local limite=$((SECONDS + 300)) codigo
    until codigo=$(curl -s -o /dev/null -w "%{http_code}" -X POST -d "grant_type=client_credentials&client_id=regulador-creg&client_secret=regulador-secreto" \
            http://localhost:8180/realms/smartgrid/protocol/openid-connect/token) && [ "$codigo" = "200" ]; do
        if [ $SECONDS -gt $limite ]; then
            registrar "Keycloak no entregó tokens en 300 s"
            return 1
        fi
        sleep 5
    done
    registrar "Keycloak entrega tokens"
}

interferir() {
    local impl=$1 dir=$2 fin=$((SECONDS + 75))
    mkdir -p "$dir/analisis"
    sleep 7
    while [ $SECONDS -lt $fin ]; do
        if [ "$impl" = "monolito" ]; then
            $MONO run --rm monolito analisis-anual --jdbc jdbc:postgresql://bd-monolito:5432/smartgrid \
                --salida "$dir/analisis" --repeticiones 20 >/dev/null 2>&1
        else
            $MASTER cierre --anio 2025 --salida "$dir/analisis" >/dev/null 2>&1
        fi
    done
}

t6() {
    local impl=$1 dir="$SALIDA/t6"
    mkdir -p "$dir"
    for cond in sin con; do
        for r in $(seq 1 "$REPETICIONES"); do
            [ "$impl" = "distribuido" ] && esperar_lag
            local desde
            desde=$(date -u +%Y-%m-%dT%H:%M:%SZ)
            limpiar_lecturas "$impl"
            registrar "T6 latencia del mapa $cond análisis anual en paralelo · $impl · repetición $r"
            if [ "$impl" = "monolito" ]; then
                $SONDA --modo polling --url http://localhost:8080/api/estado --intervalo 2000 --duracion 80 \
                    --etiqueta "t6_${impl}_${cond}_r$r" --salida "$dir" > "$dir/t6_${impl}_${cond}_r$r.log" &
            else
                $SONDA --modo websocket --url ws://localhost:8081/ws --operador todos --duracion 80 \
                    --etiqueta "t6_${impl}_${cond}_r$r" --salida "$dir" > "$dir/t6_${impl}_${cond}_r$r.log" &
            fi
            local pid=$! pid_int=""
            sleep 3
            if [ "$cond" = "con" ]; then
                interferir "$impl" "$dir" &
                pid_int=$!
            fi
            $SIM --endpoint "$(endpoint "$impl")" --escenario last-gasp --medidores "$MEDIDORES" --periodo 30 \
                --duracion 60 --inicio-corte 15 --duracion-corte 25 --etiqueta "t6sim_${impl}_${cond}_r$r" --salida "$dir" | tail -1 >> "$SALIDA/bitacora.txt"
            wait $pid
            [ -n "$pid_int" ] && wait "$pid_int"
            tail -1 "$dir/t6_${impl}_${cond}_r$r.log" | tee -a "$SALIDA/bitacora.txt"
            [ "$impl" = "distribuido" ] && logs_procesamiento "$desde" "$dir/t6_${impl}_${cond}_r${r}_procesamiento.log"
            limpiar_buffer
            sleep 10
        done
    done
}

qaw4a() {
    local dir="$SALIDA/qaw4a"
    mkdir -p "$dir"
    esperar_puerto 8180 && esperar_puerto 8082 && esperar_token || return 1
    for r in $(seq 1 "$REPETICIONES"); do
        registrar "QAW-4a API externa: 200 solicitudes/s mixtas y ráfaga de un cliente · repetición $r"
        $CARGA_API --salida "$dir" --etiqueta "qaw4a_r$r" | tail -1 | tee -a "$SALIDA/bitacora.txt"
        curl -s http://localhost:8082/v1/estado | tee -a "$SALIDA/bitacora.txt"
        echo
        sleep 30
    done
}

t1() {
    local dir="$SALIDA/t1"
    mkdir -p "$dir"
    for acks in all 1; do
        registrar "T1 reiniciando la ingesta con acks=$acks"
        KAFKA_ACKS=$acks $DIST up -d ingesta-1 ingesta-2 >/dev/null
        esperar_puerto 10001 && esperar_puerto 10002
        sleep 5
        for r in $(seq 1 "$REPETICIONES"); do
            esperar_lag
            limpiar_lecturas distribuido
            registrar "T1 latencia de ingesta con acks=$acks · repetición $r"
            $SIM --endpoint "$EP_DIST" --escenario rampa --medidores "$MEDIDORES" --rampa 4000,16000,32000 \
                --duracion-etapa 20 --drenado 30 --etiqueta "t1_acks-${acks}_r$r" --salida "$dir" | tail -1 >> "$SALIDA/bitacora.txt"
            mostrar_resumen "$dir/t1_acks-${acks}_r${r}_resumen.csv"
            limpiar_buffer
            sleep 5
        done
    done
    KAFKA_ACKS=all $DIST up -d ingesta-1 ingesta-2 >/dev/null
    esperar_puerto 10001 && esperar_puerto 10002
}

muestrear_recursos() {
    local archivo=$1
    echo "instante_ms,contenedor,cpu_pct,memoria" > "$archivo"
    while true; do
        docker stats --no-stream --format '{{.Name}},{{.CPUPerc}},{{.MemUsage}}' 2>/dev/null | while read -r linea; do
            echo "$(date +%s)000,$linea" >> "$archivo"
        done
    done
}

qaw5() {
    local escalas="${ESCALAS:-1 5 10}" dir
    for escala in $escalas; do
        if ! preparar_dataset "$escala"; then
            registrar "QAW-5 escala $escala omitida: no se pudo generar el dataset"
            continue
        fi
        dir="$SALIDA/qaw5/escala-$escala"
        mkdir -p "$dir/calentamiento"

        levantar_monolito
        cargar_monolito "$escala"
        muestrear_recursos "$dir/recursos_monolito.csv" &
        local pid_rec=$!
        registrar "QAW-5 escala $escala · monolito · 1 calentamiento y $REPETICIONES repeticiones en la misma JVM"
        $MONO run --rm monolito analisis-anual --jdbc jdbc:postgresql://bd-monolito:5432/smartgrid --salida "$dir" \
            --repeticiones "$REPETICIONES" --calentar true | grep "Análisis anual" | tee -a "$SALIDA/bitacora.txt"
        kill $pid_rec 2>/dev/null

        levantar_distribuido
        cargar_distribuido "$escala"
        esperar_lag
        for workers in ${WORKERS:-1 2 4}; do
            $DIST up -d --scale analitica-worker="$workers" analitica-worker >/dev/null
            registrar "QAW-5 escala $escala · $workers workers · esperando el registro en el Master"
            sleep 25
            $MASTER cierre --anio 2025 --salida "$dir/calentamiento" | head -1
            $MASTER cierre --anio 2025 --salida "$dir/calentamiento" | head -1
            muestrear_recursos "$dir/recursos_distribuido_${workers}w.csv" &
            pid_rec=$!
            for r in $(seq 1 "$REPETICIONES"); do
                registrar "QAW-5 escala $escala · distribuido $workers workers · repetición $r"
                $MASTER cierre --anio 2025 --salida "$dir" | head -1 | tee -a "$SALIDA/bitacora.txt"
            done
            kill $pid_rec 2>/dev/null
        done
        $DIST up -d --scale analitica-worker=2 analitica-worker >/dev/null
    done
}

tiempo_real() {
    levantar_monolito
    cargar_monolito 1
    qaw1 monolito
    qaw3 monolito
    t6 monolito
    qaw2 monolito
    levantar_distribuido
    cargar_distribuido 1
    qaw1 distribuido
    qaw3 distribuido
    t6 distribuido
    qaw2 distribuido
    qaw4a
    t1
}

uso() {
    echo "Uso: $0 {todo|tiempo-real|resto|faltante|qaw1|qaw2|qaw3|t6|qaw4a|t1|qaw5} [monolito|distribuido]"
    echo "Variables: REPETICIONES=$REPETICIONES MEDIDORES=$MEDIDORES SALIDA=$SALIDA ESCALAS='1 5 10' WORKERS='1 2 4'"
}

mkdir -p "$SALIDA"
case "${1:-}" in
    todo)
        registrar "Inicio de la batería completa"
        tiempo_real
        qaw5
        $PY src/simulador-ami/experimentos/graficas.py "$SALIDA"
        registrar "Fin de la batería completa"
        ;;
    tiempo-real) tiempo_real ;;
    qaw1|qaw2|qaw3|t6)
        case "${2:-}" in
            monolito|distribuido) ;;
            *) uso; exit 1 ;;
        esac
        "levantar_$2" || exit 1
        asegurar_datos "$2"
        "$1" "$2"
        ;;
    qaw4a|t1)
        levantar_distribuido || exit 1
        asegurar_datos distribuido
        "$1"
        ;;
    qaw5) qaw5 ;;
    faltante)
        registrar "Repetición de QAW-4a con Cache-Aside y de QAW-5 con índice cubriente"
        levantar_distribuido || exit 1
        preparar_dataset 1
        cargar_distribuido 1
        qaw4a
        qaw5
        $PY src/simulador-ami/experimentos/graficas.py "$SALIDA"
        registrar "Fin de la repetición"
        ;;
    resto)
        registrar "Reanudación de la batería: QAW-4a, T1 y QAW-5"
        levantar_distribuido || exit 1
        asegurar_datos distribuido
        qaw4a
        t1
        qaw5
        $PY src/simulador-ami/experimentos/graficas.py "$SALIDA"
        registrar "Fin de la batería completa"
        ;;
    *) uso; exit 1 ;;
esac
