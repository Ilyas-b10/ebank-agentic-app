package com.ebank.chatbot.discord;

import net.dv8tion.jda.api.JDA;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import javax.net.ssl.SSLHandshakeException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** Un echec de connexion a Discord ne doit jamais empecher le chatbot de demarrer. */
@ExtendWith(OutputCaptureExtension.class)
class DiscordBotServiceStartupTest {

    @Test
    void sslHandshakeFailureIsLoggedAsWarningAndDoesNotStopStartup(CapturedOutput output) {
        DiscordBotService bot = new DiscordBotService("jeton-test", (token, listener) -> {
            throw new IllegalStateException("Login failed", new SSLHandshakeException(
                    "PKIX path building failed: unable to find valid certification path to requested target"));
        });

        assertThatCode(bot::start).doesNotThrowAnyException();

        assertThat(bot.isConnected()).isFalse();
        assertThat(output.getOut()).contains("WARN").contains("Bot Discord desactive")
                .contains("SSLHandshakeException : PKIX path building failed")
                .contains("Le service demarre sans Discord");
        assertThatCode(bot::stop).as("arret propre sans connexion").doesNotThrowAnyException();
    }

    @Test
    void successfulConnectionIsKeptAndShutDownOnStop() {
        JDA jda = mock(JDA.class);
        DiscordBotService bot = new DiscordBotService("jeton-test", (token, listener) -> jda);

        bot.start();
        bot.stop();

        assertThat(bot.isConnected()).isTrue();
        verify(jda).shutdown();
    }

    @Test
    void rootCauseNamesTheDeepestException() {
        assertThat(DiscordBotService.rootCause(new RuntimeException("a", new IllegalArgumentException("b"))))
                .isEqualTo("IllegalArgumentException : b");
        assertThat(DiscordBotService.rootCause(new RuntimeException())).isEqualTo("RuntimeException");
    }
}
