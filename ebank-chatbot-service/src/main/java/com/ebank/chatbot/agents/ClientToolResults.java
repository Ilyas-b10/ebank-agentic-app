package com.ebank.chatbot.agents;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Derniers resultats des outils clients, par chat. Permet au bot d'envoyer tel quel le texte fixe d'un outil
 * (suivi des demandes) quand c'est le LLM qui l'a appele, au lieu de la reformulation du LLM.
 */
@Component
public class ClientToolResults {

    private final Map<Long, Map<String, String>> results = new ConcurrentHashMap<>();

    void record(long chatId, String toolName, String rawResult) {
        results.computeIfAbsent(chatId, k -> new ConcurrentHashMap<>()).put(originalName(toolName), rawResult);
    }

    /** Oublie les resultats du chat (avant de traiter un nouveau message). */
    public void clear(long chatId) {
        results.remove(chatId);
    }

    /** Resultat brut de l'outil pendant le message en cours, s'il a ete appele. */
    public Optional<String> take(long chatId, String originalToolName) {
        Map<String, String> ofChat = results.get(chatId);
        return Optional.ofNullable(ofChat == null ? null : ofChat.remove(originalToolName));
    }

    /** Nom expose « client_-_connexion_outil » -> nom d'origine (suffixe apres le dernier « _ »). */
    static String originalName(String exposed) {
        int i = exposed.lastIndexOf('_');
        return i < 0 ? exposed : exposed.substring(i + 1);
    }
}
