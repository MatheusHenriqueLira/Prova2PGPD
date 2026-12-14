#!/bin/bash
set -e

N=2000000000        # 2 bilhões (ajuste conforme o tempo que quiser esperar)
BLOCO=100000000     # Blocos de 100 milhões
THREADS_POR_CLIENTE=2

echo ">>> Compilando projeto e gerando classpath..."
mvn -q compile dependency:build-classpath -Dmdep.outputFile=cp.txt
CP="target/classes:$(cat cp.txt)"

echo "Modo,Clientes,Tempo_Segundos" > resultados.csv

for MODO in concorrente paralelo paralelo_afinidade; do
  for CLIENTES in 1 2 4 8; do
    echo ">>> Testando Modo=$MODO | Clientes=$CLIENTES"

    # Inicia o Coordenador em background e captura a saída
    java -cp target/classes Coordenador $N $BLOCO $CLIENTES > coord_out.txt &
    COORD_PID=$!
    sleep 1

    # Inicia os N clientes
    for ((c=0; c<CLIENTES; c++)); do
      CORE_INICIAL=$((c * THREADS_POR_CLIENTE))
      java -cp "$CP" Trabalhador 127.0.0.1 5000 $MODO $THREADS_POR_CLIENTE $CORE_INICIAL > /dev/null &
    done

    # Aguarda o Coordenador finalizar todos os clientes
    wait $COORD_PID

    TEMPO=$(grep "Tempo total:" coord_out.txt | awk '{print $3}')
    echo "$MODO,$CLIENTES,$TEMPO" >> resultados.csv
    echo "    Tempo: ${TEMPO}s"
    sleep 1
  done
done

echo "Concluído! Resultados salvos em resultados.csv:"
cat resultados.csv
