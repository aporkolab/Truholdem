package com.truholdem.websocket;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import com.truholdem.dto.BroadcastMessage;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Relays what this node broadcasts to the subscribers that are connected to the other nodes.
 */
@Component
@ConditionalOnProperty(name = "app.websocket.cluster.enabled", havingValue = "true")
public class RedisBroadcastRelay {

    public static final String CHANNEL = "truholdem:broadcasts";

    private static final Logger logger = LoggerFactory.getLogger(RedisBroadcastRelay.class);

    private final String nodeId = UUID.randomUUID().toString();

    private final StringRedisTemplate redisTemplate;
    private final SimpMessagingTemplate messagingTemplate;
    private final JsonMapper jsonMapper;
    private final Counter published;
    private final Counter forwarded;
    private final Counter failed;

    public RedisBroadcastRelay(
            StringRedisTemplate redisTemplate,
            SimpMessagingTemplate messagingTemplate,
            JsonMapper jsonMapper,
            MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.messagingTemplate = messagingTemplate;
        this.jsonMapper = jsonMapper;
        this.published = Counter.builder("websocket.cluster.events.published")
                .description("Messages sent to the other nodes")
                .register(meterRegistry);
        this.forwarded = Counter.builder("websocket.cluster.events.forwarded")
                .description("Messages of other nodes delivered to the clients of this node")
                .register(meterRegistry);
        this.failed = Counter.builder("websocket.cluster.events.failed")
                .description("Messages that could not be sent to the other nodes")
                .register(meterRegistry);
    }

    @EventListener
    public void publish(BroadcastMessage message) {
        try {
            JsonNode payload = jsonMapper.valueToTree(message.payload());
            redisTemplate.convertAndSend(CHANNEL,
                    jsonMapper.writeValueAsString(new RelayedMessage(nodeId, message.destination(), payload)));
            published.increment();
        } catch (RuntimeException e) {
            // The change is saved and the clients of this node know about it: that must not fail
            failed.increment();
            logger.error("Could not relay a message for {} to the other nodes", message.destination(), e);
        }
    }

    /** Called for every message on the channel, including those of this node. */
    public void receive(Message message) {
        RelayedMessage relayed = jsonMapper.readValue(message.getBody(), RelayedMessage.class);
        if (!nodeId.equals(relayed.nodeId())) {
            messagingTemplate.convertAndSend(relayed.destination(), relayed.payload());
            forwarded.increment();
        }
    }

    record RelayedMessage(String nodeId, String destination, JsonNode payload) {
    }
}
