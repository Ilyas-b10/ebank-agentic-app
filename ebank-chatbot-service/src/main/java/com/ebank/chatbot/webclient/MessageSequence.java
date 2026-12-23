package com.ebank.chatbot.webclient;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Numeros des messages web, strictement croissants (meme apres un redemarrage du chatbot : base sur l'horloge).
 * credit-service exige qu'une confirmation vienne d'un message de numero superieur a celui du brouillon, comme le
 * message_id Telegram. Le numero est attribue par le code, jamais par le client ni par le LLM.
 */
@Component
public class MessageSequence {

    private final AtomicLong last = new AtomicLong();
    private final LongSupplier clock;

    public MessageSequence() {
        this(System::currentTimeMillis);
    }

    MessageSequence(LongSupplier clock) {
        this.clock = clock;
    }

    public long next() {
        return last.updateAndGet(previous -> Math.max(previous + 1, clock.getAsLong()));
    }
}
