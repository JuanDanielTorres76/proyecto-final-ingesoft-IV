#!/bin/bash
set -u

RAIZ="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$RAIZ" || exit 1

DIST="docker compose -f src/arquitectura-distribuida/docker-compose.yml"
SIM="java -jar build/jars/simulador-ami.jar"
MASTER="java -jar build/jars/analitica-master.jar"
EP_DIST="IngestaAMI:tcp -h localhost -p 10001:tcp -h localhost -p 10002"
SALIDA="resultados/demo"
OPERADOR="${OPERADOR:-op03}"
CIRCUITO="${CIRCUITO:-C03}"
TOKEN_URL="http://localhost:8180/realms/smartgrid/protocol/openid-connect/token"
API="http://localhost:8082/v1"
mkdir -p "$SALIDA"

titulo() {
    printf '\n\033[1;34m== %s ==\033[0m\n' "$*"
}

dato() {
    printf '\033[1;33m%s\033[0m %s\n' "$1" "${2:-}"
}

pausa() {
    [ "${SIN_PAUSA:-0}" = "1" ] && return
    printf '\n\033[2m(Enter para continuar)\033[0m'
    read -r _
}

esperar_puerto() {
    local limite=$((SECONDS + 300))
    until nc -z localhost "$1" >/dev/null 2>&1; do
        [ $SECONDS -gt $limite ] && { dato "El puerto $1 no respondió"; return 1; }
        sleep 2
    done
}

token() {
    curl -s -X POST -d "grant_type=client_credentials&client_id=regulador-creg&client_secret=regulador-secreto" "$TOKEN_URL" \
        | sed -n 's/.*"access_token":"\([^"]*\)".*/\1/p'
}

lag() {
    $DIST exec -T kafka-1 /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka-1:9092 \
        --describe --group procesamiento 2>/dev/null | awk '$2=="telemetria" && $6 ~ /^[0-9]+$/ {s+=$6} END {print s+0}'
}

esperar_lag() {
    local limite=$((SECONDS + 180))
    while [ "$(lag)" -gt 0 ] && [ $SECONDS -lt $limite ]; do sleep 2; done
}

filas_desde() {
    $DIST exec -T bd-primaria psql -U smartgrid -d smartgrid -tAc "SELECT count(*) FROM lecturas WHERE ts >= '$1'" | tr -d '[:space:]'
}

preparar() {
    titulo "Preparando la arquitectura distribuida"
    $DIST up -d >/dev/null 2>&1
    for p in 10001 10002 8081 8082 8180 10200; do esperar_puerto "$p" || exit 1; done
    local n
    n=$($DIST exec -T bd-primaria psql -U smartgrid -d smartgrid -tAc "SELECT count(*) FROM transformadores" | tr -d '[:space:]')
    if [ -z "$n" ] || [ "$n" = "0" ]; then
        dato "Cargando el dataset base"
        $MASTER cargar-historico --datos-servidor /datos | tail -1
        $DIST restart procesamiento cod >/dev/null
        esperar_puerto 8081
    fi
    until [ -n "$(token)" ]; do sleep 3; done
    curl -s -o /dev/null "$API/estado"
    dato "Listo." "Mapa del operador: http://localhost:8081/?operador=$OPERADOR"
    dato "" "Consola de pérdidas: http://localhost:8081/perdidas.html"
}

corte() {
    titulo "1 · Corte del circuito $CIRCUITO (Last Gasp → Kafka → Observer → mapa)"
    dato "Abrir:" "http://localhost:8081/?operador=$OPERADOR  (el operador $OPERADOR tiene asignado $CIRCUITO)"
    dato "En 15 s se corta el circuito durante 30 s; los transformadores deben pasar a rojo y luego volver."
    $SIM --endpoint "$EP_DIST" --escenario last-gasp --medidores 2000 --periodo 10 --duracion 60 \
        --circuito-corte "$CIRCUITO" --inicio-corte 15 --duracion-corte 30 --confiable true --drenado 10 \
        --etiqueta demo_corte --salida "$SALIDA" | tail -1
}

worker() {
    titulo "2 · Cae un nodo de procesamiento a mitad de la carga (Reliable Messaging + Asynchronous Queuing)"
    local desde victima linea aceptados filas
    esperar_lag
    desde=$(date '+%Y-%m-%d %H:%M:%S')
    $SIM --endpoint "$EP_DIST" --escenario normal --medidores 5000 --periodo 5 --duracion 50 --confiable true --drenado 20 \
        --etiqueta demo_worker --salida "$SALIDA" > "$SALIDA/demo_worker.log" 2>&1 &
    local pid=$!
    sleep 15
    victima=$($DIST ps -q procesamiento | head -1)
    docker kill "$victima" >/dev/null
    dato "Segundo 15:" "se mató el contenedor $(docker inspect -f '{{.Name}}' "$victima" | tr -d /)"
    sleep 15
    $DIST up -d procesamiento >/dev/null 2>&1
    dato "Segundo 30:" "el nodo vuelve; Kafka conservó lo que llegó mientras no estaba"
    wait $pid
    linea=$(tail -1 "$SALIDA/demo_worker.log")
    aceptados=$(echo "$linea" | sed -n 's/.*aceptados=\([0-9]*\).*/\1/p')
    dato "Esperando a que Kafka quede sin pendientes..."
    esperar_lag
    sleep 3
    filas=$(filas_desde "$desde")
    dato "Aceptados por la ingesta:" "$aceptados"
    dato "Filas en la base de datos:" "$filas"
    if [ "$aceptados" = "$filas" ]; then dato "Resultado:" "0 perdidos, 0 duplicados"; else dato "Diferencia:" "$((filas - aceptados))"; fi
}

api() {
    titulo "3 · API externa detrás del Proxy de protección (JWT, límite de tasa y Cache-Aside)"
    local t
    dato "Sin token:" "$(curl -s -o /dev/null -w '%{http_code}' "$API/calidad/$CIRCUITO")"
    dato "Token alterado:" "$(curl -s -o /dev/null -w '%{http_code}' -H 'Authorization: Bearer abc.def.ghi' "$API/calidad/$CIRCUITO")"
    t=$(token)
    dato "Token válido del regulador:"
    curl -s -H "Authorization: Bearer $t" "$API/calidad/$CIRCUITO"; echo
    dato "Ráfaga de 400 solicitudes del mismo cliente (cupo: 100/s):"
    seq 400 | xargs -P 50 -I{} curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $t" "$API/calidad/$CIRCUITO" | sort | uniq -c
    dato "Estado de la API:"
    curl -s "$API/estado"; echo
}

case "${1:-}" in
    preparar) preparar ;;
    corte) corte ;;
    worker) worker ;;
    api) api ;;
    todo) corte; pausa; worker; pausa; api ;;
    *) echo "Uso: $0 {preparar|corte|worker|api|todo}"; exit 1 ;;
esac
