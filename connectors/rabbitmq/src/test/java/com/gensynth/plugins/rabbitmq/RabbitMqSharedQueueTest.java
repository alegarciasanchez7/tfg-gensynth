package com.gensynth.plugins.rabbitmq;

import com.gensynth.plugin.api.ConnectorConfig;
import com.gensynth.plugin.api.ConnectorContext;
import com.gensynth.plugin.api.ConnectorSession;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Several flows can send to the same RabbitMQ queue: each opens its own connection, declaring the
 * queue again with the same settings is harmless, and closing one session leaves the others
 * sending. Needs a broker on localhost:5672 with the default guest user; skipped without one.
 */
public class RabbitMqSharedQueueTest {

    private final RabbitMqConnectorPlugin plugin = new RabbitMqConnectorPlugin();
    private final String queue = "gensynth-test-shared-" + UUID.randomUUID();
    private Connection admin;

    @Before
    public void connectToTheLocalBroker() {
        ConnectionFactory factory = new ConnectionFactory();
        factory.setHost("localhost");
        factory.setConnectionTimeout(2_000);
        try {
            admin = factory.newConnection("gensynth-test-admin");
        } catch (Exception e) {
            Assume.assumeNoException("No RabbitMQ broker on localhost:5672", e);
        }
    }

    @After
    public void deleteTheQueue() throws Exception {
        if (admin != null) {
            try (Channel channel = admin.createChannel()) {
                channel.queueDelete(queue);
            }
            admin.close();
        }
    }

    @Test
    public void twoFlowsSendToTheSameQueue() throws Exception {
        ConnectorSession sensor = plugin.connect(config(), new ConnectorContext("Sensor", "Plant A", null));
        ConnectorSession pump = plugin.connect(config(), new ConnectorContext("Pump", "Plant B", null));
        try {
            send(sensor, "{\"flow\":\"sensor\"}");
            send(pump, "{\"flow\":\"pump\"}");
            sensor.close();
            assertTrue("closing one flow leaves the other sending", pump.isHealthy());
            send(pump, "{\"flow\":\"pump\"}");
        } finally {
            sensor.close();
            pump.close();
        }

        try (Channel channel = admin.createChannel()) {
            assertEquals(3, channel.queueDeclarePassive(queue).getMessageCount());
        }
    }

    private ConnectorConfig config() {
        Map<String, Object> raw = new HashMap<>();
        raw.put("host", "localhost");
        raw.put("username", "guest");
        raw.put("password", "guest");
        raw.put("declareQueue", queue);
        return ConnectorConfig.resolve(plugin.fields(), raw);
    }

    private static void send(ConnectorSession session, String message) throws Exception {
        session.send(message.getBytes(StandardCharsets.UTF_8), Map.of("content-type", "application/json"));
    }
}
