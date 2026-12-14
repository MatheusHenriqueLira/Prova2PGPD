#!/usr/bin/env python3
"""Gera gráficos de desempenho a partir do arquivo resultados.csv."""

import argparse
import os
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import pandas as pd


LABELS_MODO = {
    "concorrente": "Concorrente",
    "paralelo": "Paralelo",
    "paralelo_afinidade": "Paralelo com Afinidade",
}

# Paleta Okabe-Ito (segura para daltonismo: protanopia, deuteranopia e tritanopia)
CORES_MODO = {
    "concorrente": "#0072B2",        # Azul
    "paralelo": "#009E73",           # Verde-azulado
    "paralelo_afinidade": "#E69F00", # Laranja
}

MARCADORES_MODO = {
    "concorrente": "o",
    "paralelo": "s",
    "paralelo_afinidade": "^",
}


def carregar_dados(caminho_csv: str) -> pd.DataFrame:
    """Lê o CSV tratando tanto ponto quanto vírgula como separador decimal."""
    registros = []
    with open(caminho_csv, "r", encoding="utf-8") as f:
        linhas = [linha.strip() for linha in f if linha.strip()]

    cabecalho = [col.strip() for col in linhas[0].split(",")]
    tem_total_primos = "Total_Primos" in cabecalho

    for linha in linhas[1:]:  # Pula o cabeçalho
        partes = linha.split(",")
        if tem_total_primos:
            if len(partes) == 4:
                modo, clientes, _primos, tempo_str = partes
            elif len(partes) == 5:
                # Trata formato PT-BR sem aspas (ex.: concorrente,1,3001134,9,3761 -> 9.3761)
                modo, clientes, _primos, inteiro, decimal = partes
                tempo_str = f"{inteiro}.{decimal}"
            else:
                raise ValueError(f"Formato inesperado na linha: {linha}")
        else:
            if len(partes) == 3:
                modo, clientes, tempo_str = partes
            elif len(partes) == 4:
                # Trata formato PT-BR sem aspas (ex.: concorrente,1,2,1204 -> 2.1204)
                modo, clientes, inteiro, decimal = partes
                tempo_str = f"{inteiro}.{decimal}"
            else:
                raise ValueError(f"Formato inesperado na linha: {linha}")

        registros.append(
            {
                "Modo": modo,
                "Clientes": int(clientes),
                "Tempo_Segundos": float(tempo_str),
            }
        )

    df = pd.DataFrame(registros)
    df = df.sort_values(["Modo", "Clientes"]).reset_index(drop=True)
    return df


def calcular_speedup(df: pd.DataFrame) -> pd.DataFrame:
    """Calcula o speedup relativo a 1 cliente dentro de cada modo."""
    df = df.copy()
    base_por_modo = df[df["Clientes"] == 1].set_index("Modo")["Tempo_Segundos"]
    df["Speedup"] = df.apply(
        lambda row: base_por_modo[row["Modo"]] / row["Tempo_Segundos"], axis=1
    )
    return df


def plotar_linhas_tempo(df: pd.DataFrame, ax: plt.Axes) -> None:
    """Plota o tempo de execução por número de clientes (gráfico de linhas)."""
    clientes_unicos = sorted(df["Clientes"].unique())

    for modo, grupo in df.groupby("Modo", sort=False):
        ax.plot(
            grupo["Clientes"],
            grupo["Tempo_Segundos"],
            marker=MARCADORES_MODO.get(modo, "o"),
            color=CORES_MODO.get(modo),
            linewidth=2.2,
            markersize=7,
            label=LABELS_MODO.get(modo, modo),
        )
        for _, row in grupo.iterrows():
            ax.annotate(
                f"{row['Tempo_Segundos']:.3f}s",
                (row["Clientes"], row["Tempo_Segundos"]),
                textcoords="offset points",
                xytext=(0, 8),
                ha="center",
                fontsize=8,
            )

    ax.set_title("Tempo de Execução vs. Clientes", fontsize=12, fontweight="bold")
    ax.set_xlabel("Número de Clientes")
    ax.set_ylabel("Tempo (segundos)")
    ax.set_xticks(clientes_unicos)
    ax.grid(True, linestyle="--", alpha=0.4)
    ax.legend()


def plotar_barras_tempo(df: pd.DataFrame, ax: plt.Axes) -> None:
    """Plota comparação em barras agrupadas do tempo de execução."""
    clientes_unicos = sorted(df["Clientes"].unique())
    modos = list(dict.fromkeys(df["Modo"]))
    largura = 0.25
    posicoes_base = list(range(len(clientes_unicos)))

    for idx, modo in enumerate(modos):
        grupo = df[df["Modo"] == modo].set_index("Clientes")
        valores = [grupo.loc[c, "Tempo_Segundos"] for c in clientes_unicos]
        deslocamento = (idx - (len(modos) - 1) / 2) * largura
        posicoes = [p + deslocamento for p in posicoes_base]

        barras = ax.bar(
            posicoes,
            valores,
            width=largura,
            color=CORES_MODO.get(modo),
            label=LABELS_MODO.get(modo, modo),
            alpha=0.9,
        )
        for barra in barras:
            altura = barra.get_height()
            ax.annotate(
                f"{altura:.2f}s",
                xy=(barra.get_x() + barra.get_width() / 2, altura),
                xytext=(0, 3),
                textcoords="offset points",
                ha="center",
                va="bottom",
                fontsize=7.5,
            )

    ax.set_title("Comparação de Tempo por Modo", fontsize=12, fontweight="bold")
    ax.set_xlabel("Número de Clientes")
    ax.set_ylabel("Tempo (segundos)")
    ax.set_xticks(posicoes_base)
    ax.set_xticklabels([str(c) for c in clientes_unicos])
    ax.grid(True, axis="y", linestyle="--", alpha=0.4)
    ax.legend()


def plotar_speedup(df: pd.DataFrame, ax: plt.Axes) -> None:
    """Plota o speedup relativo a 1 cliente por modo."""
    clientes_unicos = sorted(df["Clientes"].unique())

    ax.plot(
        clientes_unicos,
        clientes_unicos,
        linestyle="--",
        color="gray",
        linewidth=1.5,
        label="Speedup Ideal (Linear)",
    )

    for modo, grupo in df.groupby("Modo", sort=False):
        ax.plot(
            grupo["Clientes"],
            grupo["Speedup"],
            marker=MARCADORES_MODO.get(modo, "o"),
            color=CORES_MODO.get(modo),
            linewidth=2.2,
            markersize=7,
            label=LABELS_MODO.get(modo, modo),
        )
        for _, row in grupo.iterrows():
            ax.annotate(
                f"{row['Speedup']:.2f}x",
                (row["Clientes"], row["Speedup"]),
                textcoords="offset points",
                xytext=(0, 7),
                ha="center",
                fontsize=8,
            )

    ax.set_title("Speedup Relativo (vs. 1 Cliente)", fontsize=12, fontweight="bold")
    ax.set_xlabel("Número de Clientes")
    ax.set_ylabel("Speedup (x)")
    ax.set_xticks(clientes_unicos)
    ax.grid(True, linestyle="--", alpha=0.4)
    ax.legend()


def salvar_grafico_individual(func_plot, df: pd.DataFrame, caminho_saida: str) -> None:
    """Cria e salva um gráfico individual em alta resolução."""
    fig, ax = plt.subplots(figsize=(8, 5))
    func_plot(df, ax)
    fig.tight_layout()
    fig.savefig(caminho_saida, dpi=300)
    plt.close(fig)


def gerar_todos_graficos(caminho_csv: str, pasta_saida: str) -> None:
    """Gera os gráficos individuais e um painel resumo."""
    os.makedirs(pasta_saida, exist_ok=True)
    df = calcular_speedup(carregar_dados(caminho_csv))

    salvar_grafico_individual(
        plotar_linhas_tempo, df, os.path.join(pasta_saida, "tempo_execucao_linhas.png")
    )
    salvar_grafico_individual(
        plotar_barras_tempo, df, os.path.join(pasta_saida, "tempo_execucao_barras.png")
    )
    salvar_grafico_individual(
        plotar_speedup, df, os.path.join(pasta_saida, "speedup.png")
    )

    # Painel completo com os 3 gráficos
    fig, axes = plt.subplots(1, 3, figsize=(18, 5))
    plotar_linhas_tempo(df, axes[0])
    plotar_barras_tempo(df, axes[1])
    plotar_speedup(df, axes[2])
    fig.suptitle("Resultados do Benchmark - Contar Primos", fontsize=14, fontweight="bold")
    fig.tight_layout()
    fig.savefig(os.path.join(pasta_saida, "resumo_benchmark.png"), dpi=300)
    plt.close(fig)

    print(f"Gráficos gerados com sucesso em '{pasta_saida}/':")
    for nome in sorted(os.listdir(pasta_saida)):
        if nome.endswith(".png"):
            print(f"  - {os.path.join(pasta_saida, nome)}")


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Gera gráficos de desempenho a partir de resultados.csv"
    )
    parser.add_argument(
        "-i",
        "--input",
        default="resultados.csv",
        help="Caminho do arquivo CSV de entrada (padrão: resultados.csv)",
    )
    parser.add_argument(
        "-o",
        "--output-dir",
        default="graficos",
        help="Diretório de saída para os gráficos (padrão: graficos)",
    )
    args = parser.parse_args()
    gerar_todos_graficos(args.input, args.output_dir)


if __name__ == "__main__":
    main()
