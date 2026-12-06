package com.coolxer.plugin.node.manager.service;

public class AgentClientException extends RuntimeException {

    private final boolean timeout;

    public AgentClientException(String message, boolean timeout) {
        super(message);
        this.timeout = timeout;
    }

    public boolean timeout() {
        return timeout;
    }
}
