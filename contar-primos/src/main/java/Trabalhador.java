import net.openhft.affinity.Affinity;
import net.openhft.affinity.AffinityLock;
import net.openhft.affinity.CpuLayout;

import java.io.*;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class Trabalhador {

    private static boolean ehPrimo(long n) {
        if (n < 2) return false;
        if (n == 2 || n == 3) return true;
        if (n % 2 == 0 || n % 3 == 0) return false;

        for (long d = 5; d * d <= n; d += 6) {
            if (n % d == 0 || n % (d + 2) == 0) {
                return false;
            }
        }
        return true;
    }

    private static long contarPrimosComPasso(long inicioThread, long fim, long passo) {
        long contagem = 0;
        for (long i = inicioThread; i <= fim; i += passo) {
            if (ehPrimo(i)) {
                contagem++;
            }
        }
        return contagem;
    }

    private static long contarPrimos(long inicio, long fim) {
        if (fim < 2 || inicio > fim) return 0;

        long contagem = (inicio <= 2) ? 1 : 0;
        long primeiroImpar = Math.max(inicio, 3);
        if (primeiroImpar % 2 == 0) {
            primeiroImpar++;
        }

        return contagem + contarPrimosComPasso(primeiroImpar, fim, 2);
    }

    private static long calcularEmParalelo(long inicio, long fim, ExecutorService pool, int numThreads)
            throws Exception {
        if (fim < 2 || inicio > fim) return 0;

        long totalBloco = (inicio <= 2) ? 1 : 0;
        long primeiroImpar = Math.max(inicio, 3);
        if (primeiroImpar % 2 == 0) {
            primeiroImpar++;
        }

        if (primeiroImpar > fim) {
            return totalBloco;
        }

        // Distribuição intercalada (stride) entre ímpares para balancear o custo entre threads
        long passo = 2L * numThreads;
        List<Future<Long>> futuros = new ArrayList<>();

        for (int t = 0; t < numThreads; t++) {
            long inicioThread = primeiroImpar + (2L * t);
            if (inicioThread > fim) break;

            futuros.add(pool.submit(() -> contarPrimosComPasso(inicioThread, fim, passo)));
        }

        for (Future<Long> f : futuros) {
            totalBloco += f.get();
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

                long parcial = modo.equals("concorrente")
                        ? contarPrimos(inicio, fim)
                        : calcularEmParalelo(inicio, fim, pool, numThreads);

                out.println(parcial);
            }
            System.out.println("Trabalho concluído.");
        } finally {
            if (pool != null) pool.shutdown();
        }
    }
}
