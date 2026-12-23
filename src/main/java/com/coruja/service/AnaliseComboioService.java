package com.coruja.service;

import com.coruja.client.BffRestClient;
import com.coruja.dto.*;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@ApplicationScoped
public class AnaliseComboioService {

    private static final Logger log = LoggerFactory.getLogger(AnaliseComboioService.class);
    @RestClient
    BffRestClient bffClient;

    /**
     * MÉTODO 1: ANÁLISE DE COMBOIO TRADICIONAL (Automática por data)
     */
    /**
     * MÉTODO 1: ANÁLISE DE COMBOIO TRADICIONAL
     */
    public List<VeiculoSuspeitoDTO> analisarComboio(String placaAlvo, LocalDate data, int tempoMinutos) {

        log.info("Iniciando a análise de comboio para a placa {} na data {}", placaAlvo, data);

        RadarPageDTO passagensAlvo = bffClient.buscarPassagensAlvo(placaAlvo, 1000);

        if (passagensAlvo == null || passagensAlvo.getContent() == null || passagensAlvo.getContent().isEmpty()) {
            return Collections.emptyList();
        }

        List<RadarDTO> passagensDoDia = passagensAlvo.getContent().stream()
                .filter(p -> p.getData().equals(data))
                .collect(Collectors.toList());

        if (passagensDoDia.isEmpty()) {
            return Collections.emptyList();
        }

        Map<String, VeiculoSuspeitoDTO> suspeitoDTOMap = new HashMap<>();

        for (RadarDTO alvo : passagensDoDia) {
            LocalTime horaInicio = alvo.getHora().minusMinutes(tempoMinutos);
            LocalTime horaFim = alvo.getHora().plusMinutes(tempoMinutos);

            // 🔹 ADICIONE ESTE BLOCO DE LOGS
            log.info("========================================");
            log.info("🔍 [SERVIÇO -> BFF] Solicitando passagens para cruzamento de dados:");
            log.info("   📍 Data: '{}'", alvo.getData());
            log.info("   📍 Concessionaria: '{}'", alvo.getConcessionaria());
            log.info("   📍 Rodovia: '{}'", alvo.getRodovia());
            log.info("   📍 Praça:   '{}'", alvo.getPraca());
            log.info("   📍 KM:      '{}'", alvo.getKm());
            log.info("   📍 Sentido: '{}'", alvo.getSentido());
            log.info("   ⏰ Janela:  {} até {}", horaInicio, horaFim);
            log.info("========================================");

            RadarPageDTO passagensNoLocal = null;
            try {
                passagensNoLocal = bffClient.buscarPassagensPorLocalETempo(
                        alvo.getConcessionaria(), alvo.getData() ,alvo.getRodovia(), alvo.getPraca(), alvo.getKm(), alvo.getSentido(), horaInicio, horaFim, 5000
                );
            } catch (Exception e) {
                log.warn("Erro ao buscar passagens no local {} - continuando", alvo.getRodovia(), e);
                continue;
            }

            if (passagensNoLocal == null || passagensNoLocal.getContent() == null) continue;

            for (RadarDTO suspeito : passagensNoLocal.getContent()) {
                if (suspeito.getPlaca() != null && suspeito.getPlaca().trim().equalsIgnoreCase(placaAlvo.trim())) {
                    continue;
                }

                // 🛡️ BLINDAGEM CONTRA NULOS: Evita que radares sem hora definida rebentem o cálculo de ChronoUnit
                if (alvo.getHora() == null || suspeito.getHora() == null) {
                    log.debug("Registo ignorado por falta de hora definida na placa: {}", suspeito.getPlaca());
                    continue;
                }

                long diferencaSeg = Math.abs(ChronoUnit.SECONDS.between(alvo.getHora(), suspeito.getHora()));
                EncontroDTO encontroDTO = mapearEncontro(alvo, suspeito, diferencaSeg);

                String placaTratada = suspeito.getPlaca() != null ? suspeito.getPlaca().trim().toUpperCase() : "DESCONHECIDO";
                VeiculoSuspeitoDTO suspeitoDTO = suspeitoDTOMap.computeIfAbsent(placaTratada, k -> {
                    VeiculoSuspeitoDTO dto = new VeiculoSuspeitoDTO();
                    dto.setPlaca(placaTratada);
                    return dto;
                });
                suspeitoDTO.adicionarEncontro(encontroDTO);
            }
        }

        // 🔹 AQUI ESTÁ A CORREÇÃO PRINCIPAL: FILTRAR POR LOCAIS DISTINTOS
        List<VeiculoSuspeitoDTO> resultado = suspeitoDTOMap.values().stream()
                .filter(this::isComboioVerdadeiro) // Chama o novo método validador
                .sorted(Comparator.comparingInt(VeiculoSuspeitoDTO::getQuantidadeEncontros).reversed().thenComparing(VeiculoSuspeitoDTO::getPlaca))
                .collect(Collectors.toList());

        log.info("Análise concluída: {} placas diferentes encontradas no comboio", resultado.size());
        return resultado;
    }

    /**
     * MÉTODO 2: ANÁLISE DE COMBOIO SELETIVA (Avançada)
     */
    public List<VeiculoSuspeitoDTO> analisarComboioAvancado(ComboioAvancadoRequestDTO request) {
        log.info("Iniciando análise avançada para a placa {} com {} passagens", request.getPlacaAlvo(), request.getPassagens().size());

        if (request.getPassagens() == null || request.getPassagens().isEmpty()) {
            return Collections.emptyList();
        }

        Map<String, VeiculoSuspeitoDTO> suspeitoDTOMap = new HashMap<>();

        for (RadarDTO alvo : request.getPassagens()) {

            // 💡 BLINDAGEM DE SEGURANÇA CONTRA NULL POINTER EXCEPTION
            if (alvo.getHora() == null || alvo.getData() == null) {
                log.warn("⚠️ Ignorando passagem da placa {} pois os dados de Data/Hora vieram nulos!", alvo.getPlaca());
                continue;
            }

            LocalTime horaInicio = alvo.getHora().minusMinutes(request.getTempoMinutos());
            LocalTime horaFim = alvo.getHora().plusMinutes(request.getTempoMinutos());

            RadarPageDTO passagensNoLocal = null;
            try {
                passagensNoLocal = bffClient.buscarPassagensPorLocalETempo(
                        alvo.getConcessionaria(),alvo.getData(), alvo.getRodovia(), alvo.getPraca(), alvo.getKm(), alvo.getSentido(), horaInicio, horaFim, 5000
                );
            } catch (Exception e) {
                log.warn("⚠️ Falha ou Timeout no BFF ao buscar o local {}. Ignorando e continuando...", alvo.getRodovia(), e);
                continue;
            }

            if (passagensNoLocal == null || passagensNoLocal.getContent() == null) continue;

            for (RadarDTO suspeito : passagensNoLocal.getContent()) {
                if (suspeito.getPlaca() == null || suspeito.getPlaca().trim().equalsIgnoreCase(request.getPlacaAlvo().trim())) continue;

                // 🛡️ BLINDAGEM CONTRA NULOS: Evita que radares sem hora definida rebentem o cálculo de ChronoUnit
                if (alvo.getHora() == null || suspeito.getHora() == null) {
                    log.debug("Registo ignorado por falta de hora definida na placa: {}", suspeito.getPlaca());
                    continue;
                }

                long diferencaSeg = Math.abs(ChronoUnit.SECONDS.between(alvo.getHora(), suspeito.getHora()));
                EncontroDTO encontroDTO = mapearEncontro(alvo, suspeito, diferencaSeg);

                String placaTratada = suspeito.getPlaca().trim().toUpperCase();
                VeiculoSuspeitoDTO suspeitoDTO = suspeitoDTOMap.computeIfAbsent(placaTratada, k -> {
                    VeiculoSuspeitoDTO dto = new VeiculoSuspeitoDTO();
                    dto.setPlaca(placaTratada);
                    return dto;
                });
                suspeitoDTO.adicionarEncontro(encontroDTO);
            }
        }

        // 🔹 AQUI ESTÁ A CORREÇÃO PRINCIPAL: FILTRAR POR LOCAIS DISTINTOS
        List<VeiculoSuspeitoDTO> resultado = suspeitoDTOMap.values().stream()
                .filter(this::isComboioVerdadeiro) // Chama o novo método validador
                .sorted(Comparator.comparingInt(VeiculoSuspeitoDTO::getQuantidadeEncontros).reversed().thenComparing(VeiculoSuspeitoDTO::getPlaca))
                .collect(Collectors.toList());

        return resultado;
    }

    /**
     * Verifica se o suspeito realmente acompanhou o alvo viajando entre pontos diferentes
     * e não apenas dando voltas no mesmo radar.
     */
    private boolean isComboioVerdadeiro(VeiculoSuspeitoDTO suspeito) {
        long locaisDistintos = suspeito.getEncontros().stream()
                .map(e -> {
                    String concessionaria = e.getConcessionaria() != null ? e.getConcessionaria().trim() : "";
                    String rodovia = e.getRodovia() != null ? e.getRodovia().trim() : "";
                    String sentido = e.getSentido() != null ? e.getSentido().trim() : "";
                    String km = e.getKm() != null ? e.getKm().trim() : "";

                    // Remove todos os números da string da praça usando Regex. ("Palmita 05" -> "Palmita")
                    String pracaBase = e.getPraca() != null ? e.getPraca().replaceAll("\\d+", "").trim() : "";

                    // 💡 O SEGREDO AQUI:
                    // Se a praça for "N/I" (Rondon/MonitoraSP) ou vazia, somos OBRIGADOS a usar o KM para diferenciar os locais.
                    // Sem isso, o KM590 e o KM655 gerariam a mesma chave e a IA descartaria o suspeito.
                    if (pracaBase.isEmpty() || pracaBase.equalsIgnoreCase("N/I") || pracaBase.equalsIgnoreCase("N/A")) {
                        return String.format("%s-%s-%s-%s", concessionaria, rodovia, km, sentido).toUpperCase();
                    }

                    // Caso a concessionária tenha Praça definida (Ex: CART), usamos a sua lógica original
                    // que é perfeita para evitar que KMs ligeiramente diferentes na mesma praça contem dobrado.
                    return String.format("%s-%s-%s-%s", concessionaria, rodovia, pracaBase, sentido).toUpperCase();
                })
                .distinct()
                .count();

        // Exigimos que tenha sido visto junto em pelo menos 2 localidades/radares distintos
        return locaisDistintos >= 2;
    }

    /**
     * Função utilitária para manter o código DRY (Don't Repeat Yourself) ao preencher o DTO
     */
    private EncontroDTO mapearEncontro(RadarDTO alvo, RadarDTO suspeito, long diferencaSegundos) {
        EncontroDTO dto = new EncontroDTO();
        dto.setConcessionaria(suspeito.getConcessionaria());
        dto.setRodovia(suspeito.getRodovia());
        dto.setPraca(suspeito.getPraca());
        dto.setKm(suspeito.getKm());
        dto.setSentido(suspeito.getSentido());
        dto.setData(alvo.getData());
        dto.setHoraAlvo(alvo.getHora().toString());
        dto.setHoraSuspeito(suspeito.getHora().toString());
        dto.setDiferencaSegundos(diferencaSegundos);
        return dto;
    }
}
