package com.ebank.analytics.web;

import com.ebank.analytics.streams.LiveOperation;
import com.ebank.analytics.streams.OperationCategory;
import com.ebank.analytics.streams.OperationType;
import com.ebank.analytics.streams.TestEvents;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LiveOperationsHubTest {

    @Test
    void connectionsAreCappedAndListenersReceiveEveryOperation() {
        LiveOperationsHub hub = new LiveOperationsHub(TestEvents.PROPS);   // 2 connexions max en test
        List<LiveOperation> received = new ArrayList<>();
        hub.addListener(received::add);

        hub.subscribe();
        hub.subscribe();
        assertThatThrownBy(hub::subscribe).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Trop de connexions");

        hub.publish(new LiveOperation("e1", "A1", OperationType.CREDIT, OperationCategory.DEPOSIT, 10, Instant.now()));
        assertThat(received).hasSize(1);
    }
}
