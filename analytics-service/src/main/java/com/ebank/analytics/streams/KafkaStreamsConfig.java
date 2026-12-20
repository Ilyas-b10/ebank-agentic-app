package com.ebank.analytics.streams;

import com.ebank.analytics.config.AnalyticsProperties;
import com.ebank.analytics.web.LiveOperationsHub;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.errors.StreamsUncaughtExceptionHandler.StreamThreadExceptionResponse;
import org.apache.kafka.streams.kstream.KStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.kafka.StreamsBuilderFactoryBeanCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
@EnableKafkaStreams
public class KafkaStreamsConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaStreamsConfig.class);

    /** Topic source cree au demarrage s'il n'existe pas (Kafka Streams exige que ses topics sources existent). */
    @Bean
    NewTopic operationsTopic(AnalyticsProperties props) {
        return TopicBuilder.name(props.operationsTopic()).partitions(1).replicas(1).build();
    }

    @Bean
    KStream<String, OperationEvent> operationsPipeline(StreamsBuilder builder, AnalyticsProperties props,
                                                       LiveOperationsHub hub) {
        return OperationsTopology.build(builder, props, hub::publish);
    }

    /**
     * Une erreur transitoire (Kafka demarre apres le service, topic pas encore cree) remplace le thread de
     * traitement au lieu d'arreter definitivement le flux.
     */
    @Bean
    StreamsBuilderFactoryBeanCustomizer replaceThreadOnError() {
        return factoryBean -> factoryBean.setStreamsUncaughtExceptionHandler(ex -> {
            log.warn("Thread Kafka Streams remplace apres une erreur : {}", ex.getMessage());
            return StreamThreadExceptionResponse.REPLACE_THREAD;
        });
    }
}
