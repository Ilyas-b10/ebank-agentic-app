package com.ebank.chatbot.agents;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Derniers resultats des outils clients, par chat Telegram ou par conversation web. Permet au code d'envoyer tel quel
 * le texte fixe d'un outil (suivi des demandes) quand c'est le LLM qui l'a appele, au lieu de sa reformulation.
 */
@Component
public class ClientToolResults {

    private final Map<String, Map<String, String>> results = new ConcurrentHashMap<>();

    void record(long chatId, String toolName, String rawResult) {
        record(telegramKey(chatId), toolName, rawResult);
    }

    void record(String session, String toolName, String rawResult) {
        results.computeIfAbsent(session, k -> new ConcurrentHashMap<>()).put(originalName(toolName), rawResult);
    }

    /** Oublie les resultats du chat (avant de traiter un nouveau message). */
    public void clear(long chatId) {
        clear(telegramKey(chatId));
    }

    public void clear(String session) {
        results.remove(session);
    }

    /** Resultat brut de l'outil pendant le message en cours, s'il a ete appele. */
    public Optional<String> take(long chatId, String originalToolName) {
        return take(telegramKey(chatId), originalToolName);
    }

    public Optional<String> take(String session, String originalToolName) {
        Map<String, String> ofSession = results.get(session);
        return Optional.ofNullable(ofSession == null ? null : ofSession.remove(originalToolName));
    }

    static String telegramKey(long chatId) {
        return "telegram:" + chatId;
    }

    /** Nom expose « client_-_connexion_outil » -> nom d'origine (suffixe apres le dernier « _ »). */
    static String originalName(String exposed) {
        int i = exposed.lastIndexOf('_');
        return i < 0 ? exposed : exposed.substring(i + 1);
    }
}
