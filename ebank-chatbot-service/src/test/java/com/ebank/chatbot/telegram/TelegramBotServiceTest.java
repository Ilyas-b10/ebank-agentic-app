package com.ebank.chatbot.telegram;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TelegramBotServiceTest {

    @Test
    void theBotTokenNeverReachesTheLogs() {
        String error = "I/O error on GET request for \"https://api.telegram.org/bot123:abc/getUpdates\": timeout";

        assertThat(TelegramBotService.withoutToken(error, "123:abc")).doesNotContain("123:abc").contains("bot***/getUpdates");
        assertThat(TelegramBotService.withoutToken(null, "123:abc")).isNull();
    }
}
