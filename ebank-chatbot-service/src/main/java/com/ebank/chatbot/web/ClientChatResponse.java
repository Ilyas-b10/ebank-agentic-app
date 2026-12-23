package com.ebank.chatbot.web;

import java.math.BigDecimal;

/**
 * Reponse de l'assistant de l'espace client : en plus du texte, le brouillon de demande de credit en attente de
 * confirmation (l'interface affiche alors les boutons Confirmer / Annuler) et la reference d'une demande creee.
 */
public class ClientChatResponse extends ChatResponse {

    /** Brouillon a confirmer (rien n'est enregistre avant la confirmation). */
    public record Draft(BigDecimal amount, int durationMonths) {
    }

    private Draft pendingDraft;
    private String createdReference;

    public ClientChatResponse() {
    }

    public ClientChatResponse(String conversationId, String response, Draft pendingDraft, String createdReference) {
        super(conversationId, response);
        this.pendingDraft = pendingDraft;
        this.createdReference = createdReference;
    }

    public Draft getPendingDraft() {
        return pendingDraft;
    }

    public void setPendingDraft(Draft pendingDraft) {
        this.pendingDraft = pendingDraft;
    }

    public String getCreatedReference() {
        return createdReference;
    }

    public void setCreatedReference(String createdReference) {
        this.createdReference = createdReference;
    }
}
