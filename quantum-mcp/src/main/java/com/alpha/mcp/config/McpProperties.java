package com.alpha.mcp.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
@Component
@ConfigurationProperties(prefix = "ai.mcp")
public class McpProperties {

    private boolean enabled = false;

    private String issuer = "http://localhost:8080";

    private String resource = "http://localhost:8080/mcp";

    private String endpoint = "/mcp";

    private Duration authorizationCodeTtl = Duration.ofMinutes(5);

    private Duration accessTokenTtl = Duration.ofMinutes(15);

    private Duration refreshTokenTtl = Duration.ofDays(30);

    /** 当前身份缓存 TTL：角色/权限变更在其他实例上最多延迟这么久生效 */
    private Duration currentUserCacheTtl = Duration.ofSeconds(60);

    /** 当前身份缓存条目上限 */
    private long currentUserCacheMaxSize = 10_000;

    private List<String> defaultScopes = new ArrayList<>(List.of(
            "system.user.read",
            "system.dept.read",
            "system.role.read"
    ));

    private Map<String, Client> clients = new LinkedHashMap<>();

    public Client requireClient(String clientId) {
        Client client = clients.get(clientId);
        if (client == null) {
            throw new IllegalArgumentException("OAuth client is not allowed");
        }
        return client;
    }

    public String normalizedResource(String requestedResource) {
        return requestedResource == null || requestedResource.isBlank() ? resource : requestedResource.trim();
    }

    public String normalizedIssuer() {
        return stripTrailingSlash(issuer);
    }

    public String normalizedEndpoint() {
        return endpoint == null || endpoint.isBlank() ? "/mcp" : endpoint;
    }

    private static String stripTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String trimmed = value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    @Data
    public static class Client {

        private String name = "MCP Client";

        private List<String> redirectUris = new ArrayList<>();

        private List<String> scopes = new ArrayList<>();
    }
}
