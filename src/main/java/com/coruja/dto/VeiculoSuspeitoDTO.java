package com.coruja.dto;

import lombok.Data;
import lombok.ToString;

import java.util.ArrayList;
import java.util.List;

@Data
@ToString
public class VeiculoSuspeitoDTO {
    private String placa;
    private int quantidadeEncontros;

    //Campos API do Detran
    private String marcaModelo;
    private String cor;
    private String municipio;
    private String uf;
    private String anoModelo;
    private String nomeProprietario;
    private String cpfProprietario;

    // 🔹 1. Renomeado de locaisDeEncontro para encontros
    // Para o Lombok gerar o getEncontros() que usamos no Service
    private List<EncontroDTO> encontros = new ArrayList<>();

    public void adicionarEncontro(EncontroDTO encontro) {
        this.encontros.add(encontro);
        this.quantidadeEncontros++;
    }

    // 🔹 2. NOVO: Método auxiliar (Altamente recomendado)
    // Se o seu FrontEnd precisar exibir em quantos radares/praças DIFERENTES
    // esse suspeito foi visto, essa informação já vai pronta no JSON!
    public long getQuantidadeLocaisDistintos() {
        if (encontros == null || encontros.isEmpty()) {
            return 0;
        }

        return encontros.stream()
                .map(e -> String.format("%s-%s-%s-%s",
                        e.getRodovia() != null ? e.getRodovia() : "",
                        e.getPraca() != null ? e.getPraca() : "",
                        e.getSentido() != null ? e.getSentido() : "",
                        e.getKm() != null ? e.getKm() : ""))
                .distinct()
                .count();
    }
}
