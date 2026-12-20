package com.ebank.credit.web;

import com.ebank.credit.dto.TelegramDtos.ChatLinkStatusDto;
import com.ebank.credit.dto.TelegramDtos.LinkChatRequest;
import com.ebank.credit.dto.TelegramDtos.LinkCodeDto;
import com.ebank.credit.dto.TelegramDtos.LinkStatusDto;
import com.ebank.credit.security.CurrentClientResolver;
import com.ebank.credit.telegram.TelegramLink;
import com.ebank.credit.telegram.TelegramLinkService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Liaison Telegram.
 * - CLIENT (Angular, JWT) : code de liaison, etat, deliaison. Le client est resolu a partir du jeton.
 * - Chatbot uniquement (role SERVICE + azp ebank-chatbot) : /lier CODE et etat d'un chat.
 */
@RestController
@RequestMapping("/api/telegram")
public class TelegramLinkController {

    private final TelegramLinkService service;
    private final CurrentClientResolver clientResolver;

    public TelegramLinkController(TelegramLinkService service, CurrentClientResolver clientResolver) {
        this.service = service;
        this.clientResolver = clientResolver;
    }

    @PostMapping("/link-code")
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<LinkCodeDto> newCode(Authentication authentication) {
        var generated = service.generateCode(clientResolver.clientId(authentication));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new LinkCodeDto(generated.code(), generated.expiresAt(), generated.ttl().toSeconds()));
    }

    @GetMapping("/link")
    @PreAuthorize("hasRole('CLIENT')")
    public LinkStatusDto myLink(Authentication authentication) {
        return service.linkOfClient(clientResolver.clientId(authentication))
                .map(l -> new LinkStatusDto(true, l.getLinkedAt()))
                .orElse(new LinkStatusDto(false, null));
    }

    @DeleteMapping("/link")
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<Void> unlink(Authentication authentication) {
        service.unlink(clientResolver.clientId(authentication));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/links")
    @PreAuthorize("@chatbotAccess.isChatbot(authentication)")
    public ChatLinkStatusDto link(@RequestBody(required = false) LinkChatRequest body) {
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Corps manquant");
        }
        TelegramLink link = service.link(body.chatId(), body.code());
        return new ChatLinkStatusDto(link != null);
    }

    @GetMapping("/links/{chatId}")
    @PreAuthorize("@chatbotAccess.isChatbot(authentication)")
    public ChatLinkStatusDto chatStatus(@PathVariable Long chatId) {
        return new ChatLinkStatusDto(service.clientIdOfChat(chatId).isPresent());
    }
}
