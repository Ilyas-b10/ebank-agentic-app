package com.ebank.chatbot.discord;

import jakarta.annotation.PreDestroy;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.requests.GatewayIntent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.BiFunction;

/**
 * Bot Discord (JDA). Repond aux messages prives et aux messages d'un serveur ou le bot est mentionne.
 * Active des que discord.bot.token (variable DISCORD_BOT_TOKEN) est renseigne.
 * Depuis la phase 4, aucune donnee bancaire n'est accessible sur Discord (pas de liaison de compte sur ce canal) :
 * le bot n'appelle ni le LLM ni aucun outil et renvoie une reponse fixe qui oriente vers la liaison Telegram.
 * Le "MESSAGE CONTENT INTENT" doit etre active dans le portail developpeur Discord.
 */
@Component
// Demarre uniquement si DISCORD_BOT_TOKEN est defini (le service demarre sans token)
@ConditionalOnExpression("'${discord.bot.token:}'.trim() != ''")
public class DiscordBotService extends ListenerAdapter {

    private static final Logger log = LoggerFactory.getLogger(DiscordBotService.class);
    static final String NO_BANK_DATA = """
            Pour votre sécurité, l'assistant bancaire n'est pas disponible sur Discord : aucune donnée bancaire n'y est accessible.
            Pour déposer ou suivre une demande de crédit, reliez votre compte Telegram depuis votre espace client EBank \
            (Mon espace, carte Telegram), puis écrivez au bot EBank sur Telegram.""";

    private final String token;
    /** Construction et connexion de JDA (remplacable dans les tests). */
    private final BiFunction<String, DiscordBotService, JDA> connector;
    private volatile JDA jda;

    @org.springframework.beans.factory.annotation.Autowired
    public DiscordBotService(@Value("${discord.bot.token}") String token) {
        this(token, DiscordBotService::connect);
    }

    DiscordBotService(String token, BiFunction<String, DiscordBotService, JDA> connector) {
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("DISCORD_BOT_TOKEN est vide");
        }
        this.token = token;
        this.connector = connector;
    }

    private static JDA connect(String token, DiscordBotService listener) {
        return JDABuilder.createLight(token, List.of(
                        GatewayIntent.GUILD_MESSAGES,
                        GatewayIntent.DIRECT_MESSAGES,
                        GatewayIntent.MESSAGE_CONTENT))
                .addEventListeners(listener)
                .build();
    }

    /**
     * Connexion a Discord, NON BLOQUANTE : Discord est un canal annexe. Si la connexion echoue (reseau, proxy ou
     * antivirus qui intercepte TLS : SSLHandshakeException PKIX, jeton refuse...), un WARN est journalise et le service
     * demarre sans Discord ; l'API REST, l'assistant web et Telegram restent disponibles.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        try {
            jda = connector.apply(token, this);
            log.info("Discord bot started");
        } catch (RuntimeException e) {
            jda = null;
            log.warn("Bot Discord desactive : connexion a Discord impossible ({}). Le service demarre sans Discord ; "
                    + "verifiez le reseau, le proxy ou le certificat TLS (erreur PKIX : l'autorite qui a signe le "
                    + "certificat n'est pas dans le truststore Java) et DISCORD_BOT_TOKEN, puis redemarrez le service.",
                    rootCause(e));
            log.debug("Detail de l'echec de connexion Discord", e);
        }
    }

    /** true si le bot est connecte (false apres un echec de demarrage). */
    public boolean isConnected() {
        return jda != null;
    }

    static String rootCause(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        return root.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : " : " + message);
    }

    @PreDestroy
    public void stop() {
        if (jda != null) {
            jda.shutdown();
        }
    }

    @Override
    public void onMessageReceived(MessageReceivedEvent event) {
        if (event.getAuthor().isBot()) {
            return;
        }
        User self = event.getJDA().getSelfUser();
        boolean isPrivate = event.isFromType(ChannelType.PRIVATE);
        boolean mentioned = event.getMessage().getMentions().getUsers().contains(self);
        if (!isPrivate && !mentioned) {
            return;
        }

        String content = event.getMessage().getContentRaw()
                .replace("<@" + self.getId() + ">", "")
                .replace("<@!" + self.getId() + ">", "")
                .trim();
        if (content.isEmpty()) {
            return;
        }

        // Reponse fixe, sans LLM ni outil : aucune donnee bancaire sur ce canal.
        event.getChannel().sendMessage(NO_BANK_DATA).queue(null,
                e -> log.warn("Discord sendMessage failed : {}", e.getMessage()));
    }
}
