package com.moovpark.moovapp.ai.internal;

import com.moovpark.moovapp.ai.ParentPulseAi;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Cầu nối Parent Pulse sang {@link AiGateway} (cùng công tắc/mode AI với các tính năng khác). */
@Service
class ParentPulseAiService implements ParentPulseAi {

    private final AiGateway gateway;

    ParentPulseAiService(AiGateway gateway) {
        this.gateway = gateway;
    }

    @Override
    public Result summarize(UUID requestId, Request request) {
        return gateway.parentPulse(requestId, request);
    }

    @Override
    public boolean available() {
        return gateway.available();
    }
}
