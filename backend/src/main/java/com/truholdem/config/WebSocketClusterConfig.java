package com.truholdem.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.truholdem.websocket.RedisBroadcastRelay;

@Configuration
@ConditionalOnProperty(name = "app.websocket.cluster.enabled", havingValue = "true")
public class WebSocketClusterConfig {

    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            RedisBroadcastRelay relay,
            @Qualifier("clusterMessageExecutor") ThreadPoolTaskExecutor executor) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.setTaskExecutor(executor);
        container.addMessageListener(
                (message, pattern) -> relay.receive(message), ChannelTopic.of(RedisBroadcastRelay.CHANNEL));
        return container;
    }

    /** One thread: with more of them, clients could get an older state after a newer one. */
    @Bean(defaultCandidate = false)
    public ThreadPoolTaskExecutor clusterMessageExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setThreadNamePrefix("cluster-message-");
        return executor;
    }
}
