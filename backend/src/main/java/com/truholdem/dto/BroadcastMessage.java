package com.truholdem.dto;

/**
 * A message that went out to the subscribers of a topic on this node. In a cluster it is relayed to the
 * subscribers on the other nodes.
 */
public record BroadcastMessage(String destination, Object payload) {
}
