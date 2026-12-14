import java.io.*;
import java.math.BigInteger;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;

public class Coordenador {
    private static final int PORTA = 5000;

    private final long nTotal;
    private final long tamanhoBloco;
    private final int numClientes;

    private final AtomicLong proximoInicio = new AtomicLong(1);
    private BigInteger somaTotal = BigInteger.ZERO;

    private final CountDownLatch inicioLiberado = new CountDownLatch(1);
    private final CountDownLatch todosFinalizados;

    public Coordenador(long nTotal, long tamanhoBloco, int numClientes) {
        this.nTotal = nTotal;
        this.tamanhoBloco = tamanhoBloco;
        this.numClientes = numClientes;
        this.todosFinalizados = new CountDownLatch(numClientes);
    }

    private synchronized void adicionarSomaParcial(BigInteger parcial) {
        somaTotal = somaTotal.add(parcial);
    }

    public void iniciar() throws Exception {
        try (ServerSocket serverSocket = new ServerSocket(PORTA)) {
            System.out.printf("Coordenador na porta %d | N = %d | Bloco = %d | Aguardando %d cliente(s)...%n",
                    PORTA, nTotal, tamanhoBloco, numClientes);

            for (int i = 1; i <= numClientes; i++) {
                Socket socket = serverSocket.accept();
                System.out.printf("Cliente %d/%d conectado: %s%n", i, numClientes, socket.getRemoteSocketAddress());
                new Thread(new ManipuladorCliente(socket, i)).start();
            }

            System.out.println("Todos os clientes conectados. Iniciando processamento...");
            long t0 = System.nanoTime();
            inicioLiberado.countDown(); // Libera todos os trabalhadores ao mesmo tempo

            todosFinalizados.await();   // Aguarda todos terminarem
            long t1 = System.nanoTime();

            double segundos = (t1 - t0) / 1_000_000_000.0;
            System.out.println("==========================================");
            System.out.println("Soma Total: " + somaTotal);
            System.out.printf("Tempo total: %.4f segundos%n", segundos);
            System.out.println("==========================================");
        }
    }

    private class ManipuladorCliente implements Runnable {
        private final Socket socket;
        private final int id;

        ManipuladorCliente(Socket socket, int id) {
            this.socket = socket;
            this.id = id;
        }

        @Override
        public void run() {
            try (
                BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                PrintWriter out = new PrintWriter(socket.getOutputStream(), true)
            ) {
                inicioLiberado.await();

                while (true) {
                    long inicio = proximoInicio.getAndAdd(tamanhoBloco);
                    if (inicio > nTotal) {
                        out.println("-1 -1"); // Sinal de encerramento
                        break;
                    }
                    long fim = Math.min(inicio + tamanhoBloco - 1, nTotal);

                    // Envia o bloco [inicio, fim]
                    out.println(inicio + " " + fim);

                    // Aguarda a soma parcial do trabalhador
                    String resposta = in.readLine();
                    if (resposta == null) {
                        System.err.printf("Cliente %d desconectou inesperadamente.%n", id);
                        break;
                    }
                    adicionarSomaParcial(new BigInteger(resposta.trim()));
                }
            } catch (Exception e) {
                System.err.printf("Erro no cliente %d: %s%n", id, e.getMessage());
            } finally {
                try { socket.close(); } catch (IOException ignored) {}
                todosFinalizados.countDown();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("Uso: java Coordenador <N> <TAMANHO_BLOCO> <NUM_CLIENTES>");
            System.out.println("Exemplo: java Coordenador 1000000000 50000000 2");
            return;
        }
        long n = Long.parseLong(args[0]);
        long bloco = Long.parseLong(args[1]);
        int clientes = Integer.parseInt(args[2]);

        new Coordenador(n, bloco, clientes).iniciar();
    }
}