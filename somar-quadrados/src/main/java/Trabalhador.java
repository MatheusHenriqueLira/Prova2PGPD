import net.openhft.affinity.Affinity;
import net.openhft.affinity.AffinityLock;
import net.openhft.affinity.CpuLayout;

import java.io.*;
import java.math.BigInteger;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class Trabalhador {

    private static BigInteger somarQuadrados(long inicio, long fim) {
        long sumHi = 0;
        long sumLo = 0;

        for (long i = inicio; i <= fim; i++) {
            long hi = Math.multiplyHigh(i, i);
            long lo = i * i;

            long prevLo = sumLo;
            sumLo += lo;
            if (Long.compareUnsigned(sumLo, prevLo) < 0) {
                sumHi++;
            }
            sumHi += hi;
        }

        return new BigInteger(Long.toUnsignedString(sumHi)).shiftLeft(64)
                .add(new BigInteger(Long.toUnsignedString(sumLo)));
    }

    private static BigInteger calcularEmParalelo(long inicio, long fim, ExecutorService pool, int numThreads)
            throws Exception {
        long totalElementos = fim - inicio + 1;
        long fatia = totalElementos / numThreads;
        List<Future<BigInteger>> futuros = new ArrayList<>();

        for (int t = 0; t < numThreads; t++) {
            long subInicio = inicio + (t * fatia);
            long subFim = (t == numThreads - 1) ? fim : (subInicio + fatia - 1);

            if (subInicio > fim) break;

            futuros.add(pool.submit(() -> somarQuadrados(subInicio, subFim)));
        }

        BigInteger totalBloco = BigInteger.ZERO;
        for (Future<BigInteger> f : futuros) {
            totalBloco = totalBloco.add(f.get());
        }
        return totalBloco;
    }

    private static int[] obterCpusOrdenadasPorNucleoFisico() {
        CpuLayout layout = AffinityLock.cpuLayout();
        int total = layout.cpus();
        List<Integer> cpus = new ArrayList<>(total);
        for (int i = 0; i < total; i++) {
            cpus.add(i);
        }
        // Prioriza 1 thread por núcleo físico (threadId == 0) antes dos irmãos de Hyper-Threading (SMT)
        cpus.sort(Comparator.comparingInt((Integer cpu) -> layout.threadId(cpu))
                .thenComparingInt(layout::socketId)
                .thenComparingInt(layout::coreId)
                .thenComparingInt(cpu -> cpu));
        return cpus.stream().mapToInt(Integer::intValue).toArray();
    }

    private static ExecutorService criarPool(String modo, int numThreads, int coreInicial) {
        if (modo.equals("concorrente")) {
            return null;
        }
        if (modo.equals("paralelo")) {
            return Executors.newFixedThreadPool(numThreads);
        }
        if (modo.equals("paralelo_afinidade")) {
            int[] cpusOrdenadas = obterCpusOrdenadasPorNucleoFisico();
            AtomicInteger contador = new AtomicInteger(0);

            ThreadFactory factoryComAfinidade = runnable -> new Thread(() -> {
                int idx = (coreInicial + contador.getAndIncrement()) % cpusOrdenadas.length;
                int cpuId = cpusOrdenadas[idx];
                Affinity.setAffinity(cpuId); // Fixa esta thread em um núcleo físico distinto
                runnable.run();
            });

            return Executors.newFixedThreadPool(numThreads, factoryComAfinidade);
        }
        throw new IllegalArgumentException("Modo inválido: " + modo);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("Uso: java Trabalhador <IP> <PORTA> <MODO> [NUM_THREADS] [CORE_INICIAL]");
            System.out.println("Modos: concorrente | paralelo | paralelo_afinidade");
            return;
        }

        String host = args[0];
        int porta = Integer.parseInt(args[1]);
        String modo = args[2].toLowerCase();
        int numThreads = (args.length >= 4)
                ? Integer.parseInt(args[3])
                : Runtime.getRuntime().availableProcessors();
        int coreInicial = (args.length >= 5) ? Integer.parseInt(args[4]) : 0;

        ExecutorService pool = criarPool(modo, numThreads, coreInicial);

        try (
            Socket socket = new Socket(host, porta);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            PrintWriter out = new PrintWriter(socket.getOutputStream(), true)
        ) {
            System.out.printf("Conectado a %s:%d | Modo: %s | Threads: %d | Core inicial: %d%n",
                    host, porta, modo, modo.equals("concorrente") ? 1 : numThreads, coreInicial);

            String linha;
            while ((linha = in.readLine()) != null) {
                String[] partes = linha.trim().split("\\s+");
                long inicio = Long.parseLong(partes[0]);
                long fim = Long.parseLong(partes[1]);

                if (inicio == -1) break;

                BigInteger parcial = modo.equals("concorrente")
                        ? somarQuadrados(inicio, fim)
                        : calcularEmParalelo(inicio, fim, pool, numThreads);

                out.println(parcial.toString());
            }
            System.out.println("Trabalho concluído.");
        } finally {
            if (pool != null) pool.shutdown();
        }
    }
}