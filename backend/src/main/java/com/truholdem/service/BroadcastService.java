package com.truholdem.service;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.truholdem.dto.BroadcastMessage;

/**
 * Sends messages to the subscribers of a topic.
 */
@Service
public class BroadcastService {

    private final SimpMessagingTemplate messagingTemplate;
    private final ApplicationEventPublisher eventPublisher;

    public BroadcastService(SimpMessagingTemplate messagingTemplate, ApplicationEventPublisher eventPublisher) {
        this.messagingTemplate = messagingTemplate;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Sends the message once the running transaction is committed, so that nobody hears about a change
     * that is rolled back or that they cannot read yet.
     */
    public void send(String destination, Object payload) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            sendNow(destination, payload);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                sendNow(destination, payload);
            }
        });
    }

    private void sendNow(String destination, Object payload) {
        messagingTemplate.convertAndSend(destination, payload);
        eventPublisher.publishEvent(new BroadcastMessage(destination, payload));
    }
}
