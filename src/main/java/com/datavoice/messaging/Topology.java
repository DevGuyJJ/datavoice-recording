package com.datavoice.messaging;

public final class Topology {
    public static final String EXCHANGE = "recording.exchange";
    public static final String QUEUE = "recording.events";
    public static final String ROUTING_KEY = "recording.events";

    public static final String RETRY_QUEUE = "recording.events.retry";
    public static final String RETRY_KEY = "recording.events.retry";

    public static final String DLX = "recording.dlx";
    public static final String DLQ = "recording.events.dlq";
    public static final String DEAD_KEY = "dead";

    private Topology() {
    }
}
