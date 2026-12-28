package com.ebank.chatbot.telegram;

import com.ebank.chatbot.utils.MessageUtils;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bot Telegram en long polling (API Bot officielle, sans bibliotheque tierce).
 * Active des que telegram.bot.token (variable TELEGRAM_BOT_TOKEN) est renseigne.
 * La reponse a chaque message est decidee par TelegramUpdateHandler : liaison, invitation a lier le compte
 * (chat non relie, sans LLM) ou agent client (chat relie, chatId et message_id injectes via le ToolContext).
 */
@Component
// Demarre uniquement si TELEGRAM_BOT_TOKEN est defini (le service demarre sans token)
@ConditionalOnExpression("'${telegram.bot.token:}'.trim() != ''")
public class TelegramBotService {

    private static final Logger log = LoggerFactory.getLogger(TelegramBotService.class);
    private static final int TELEGRAM_MAX_LENGTH = 4000;

    private final TelegramUpdateHandler handler;
    private final RestClient restClient;
    private final String token;
    private final ExecutorService executor = Executors.newFixedThreadPool(8);

    private volatile boolean running = false;
    private Thread pollingThread;

    public TelegramBotService(TelegramUpdateHandler handler, @Value("${telegram.bot.token}") String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("TELEGRAM_BOT_TOKEN est vide");
        }
        this.handler = handler;
        this.token = token;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(10));
        // Le long polling dure 30 s : le timeout de lecture doit etre superieur
        requestFactory.setReadTimeout(Duration.ofSeconds(45));

        this.restClient = RestClient.builder()
                .baseUrl("https://api.telegram.org/bot" + token)
                .requestFactory(requestFactory)
                .build();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        running = true;
        pollingThread = new Thread(this::pollLoop, "telegram-polling");
        pollingThread.setDaemon(true);
        pollingThread.start();
        log.info("Telegram bot started (long polling)");
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (pollingThread != null) {
            pollingThread.interrupt();
        }
        executor.shutdownNow();
    }

    private void pollLoop() {
        long offset = 0;
        while (running) {
            try {
                final long currentOffset = offset;
                JsonNode response = restClient.get()
                        .uri(uriBuilder -> uriBuilder.path("/getUpdates")
                                .queryParam("timeout", 30)
                                .queryParam("offset", currentOffset)
                                .build())
                        .retrieve()
                        .body(JsonNode.class);

                if (response != null && response.path("ok").asBoolean(false)) {
                    for (JsonNode update : response.path("result")) {
                        offset = update.path("update_id").asLong() + 1;
                        handleUpdate(update);
                    }
                }
            } catch (Exception e) {
                if (!running) {
                    break;
                }
                log.warn("Telegram polling error : {}", withoutToken(e.getMessage(), token));
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    private void handleUpdate(JsonNode update) {
        JsonNode message = update.path("message");
        String text = message.path("text").asText("");
        if (text.isBlank() || !message.path("chat").has("id")) {
            return;
        }
        // Identite du chat et numero du message : lus ici, dans le message Telegram, jamais fournis par le LLM
        long chatId = message.path("chat").path("id").asLong();
        long messageId = message.path("message_id").asLong();
        String chatType = message.path("chat").path("type").asText("");

        executor.submit(() -> {
            try {
                sendTyping(chatId);
                String answer = handler.handle(new TelegramUpdateHandler.Incoming(chatId, messageId, chatType, text));
                sendMessage(chatId, answer);
            } catch (Exception e) {
                log.error("Error while handling Telegram message", e);
                sendMessage(chatId, "Une erreur est survenue lors du traitement de votre demande.");
            }
        });
    }

    /** Une erreur reseau contient l'URL appelee, donc le jeton du bot : il ne doit jamais arriver dans les logs. */
    static String withoutToken(String message, String token) {
        return message == null ? null : message.replace(token, "***");
    }

    private void sendTyping(long chatId) {
        try {
            restClient.post()
                    .uri("/sendChatAction")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("chat_id", chatId, "action", "typing"))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception e) {
            log.debug("sendChatAction failed : {}", withoutToken(e.getMessage(), token));
        }
    }

    private void sendMessage(long chatId, String text) {
        for (String part : MessageUtils.split(text, TELEGRAM_MAX_LENGTH)) {
            try {
                restClient.post()
                        .uri("/sendMessage")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("chat_id", chatId, "text", part))
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception e) {
                log.error("Telegram sendMessage failed : {}", withoutToken(e.getMessage(), token));
            }
        }
    }
}
