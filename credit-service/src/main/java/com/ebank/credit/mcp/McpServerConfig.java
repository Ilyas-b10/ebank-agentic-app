package com.ebank.credit.mcp;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class McpServerConfig {

    /** Expose les outils @Tool de CreditMcpTools sur le serveur MCP (SSE : /sse, /mcp/message). */
    @Bean
    public ToolCallbackProvider creditTools(CreditMcpTools creditMcpTools) {
        return MethodToolCallbackProvider.builder().toolObjects(creditMcpTools).build();
    }
}
