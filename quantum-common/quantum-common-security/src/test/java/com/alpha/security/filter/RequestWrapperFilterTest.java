package com.alpha.security.filter;

import com.alpha.framework.config.JacksonConfig;
import com.alpha.security.config.SecurityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RequestWrapperFilterTest {

    @Test
    void limitsJsonBodyIncludingRequestsWithoutKnownLength() throws Exception {
        var request = new MockHttpServletRequest("POST", "/resource") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContentType("application/json");
        request.setContent(new JacksonConfig().jsonMapper().writeValueAsBytes(java.util.Map.of("notes", "a".repeat(2 * 1024 * 1024))));
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter(new SecurityProperties()).doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void configuredJsonBodyLimitApplies() throws Exception {
        var properties = new SecurityProperties();
        properties.setMaxJsonBody(org.springframework.util.unit.DataSize.ofKilobytes(1));
        var request = new MockHttpServletRequest("POST", "/resource");
        request.setContentType("application/json");
        request.setContent(("{\"notes\":\"" + "a".repeat(2048) + "\"}").getBytes(StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter(properties).doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    void globalXssStrippingIsOffByDefault() throws Exception {
        assertThat(new SecurityProperties().isXssEnabled()).isFalse();
        var seen = sendJsonAndForm(new SecurityProperties(), new JacksonConfig());
        assertThat(seen).containsExactly("<b>x</b>", "<b>y</b>");
    }

    @Test
    void enablingXssStripsJsonStringsAndFormParams() throws Exception {
        var properties = new SecurityProperties();
        properties.setXssEnabled(true);
        var seen = sendJsonAndForm(properties, xssEnabledJackson());
        assertThat(seen).containsExactly("x", "y");
    }

    @Test
    void keepsPasswordsAndRichTextForExcludedRoutes() throws Exception {
        var properties = new SecurityProperties();
        properties.setXssEnabled(true);
        properties.setXssExcludes(List.of("/rich-text"));
        var mapper = xssEnabledJackson();

        var request = new MockHttpServletRequest("POST", "/rich-text");
        request.setContentType("application/json");
        request.setContent("""
            {"newPassword":"pass<a>word","notes":"<p>Hello</p>"}
            """.getBytes(StandardCharsets.UTF_8));
        filter(properties).doFilter(request, new MockHttpServletResponse(), (wrapped, response) -> {
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes((jakarta.servlet.http.HttpServletRequest) wrapped));
            try {
                var body = mapper.jsonMapper().readValue(wrapped.getInputStream(), Body.class);
                assertThat(body.newPassword()).isEqualTo("pass<a>word");
                assertThat(body.notes()).isEqualTo("<p>Hello</p>");
            } finally {
                RequestContextHolder.resetRequestAttributes();
            }
        });
    }

    /** 经过滤器后 controller 看到的 JSON notes 字段与表单参数 notes。 */
    private List<String> sendJsonAndForm(SecurityProperties properties, JacksonConfig jackson) throws Exception {
        var seen = new java.util.ArrayList<String>();
        var json = new MockHttpServletRequest("POST", "/resource");
        json.setContentType("application/json");
        json.setContent("{\"notes\":\"<b>x</b>\"}".getBytes(StandardCharsets.UTF_8));
        filter(properties).doFilter(json, new MockHttpServletResponse(), (wrapped, response) -> {
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes((jakarta.servlet.http.HttpServletRequest) wrapped));
            try {
                seen.add(jackson.jsonMapper().readValue(wrapped.getInputStream(), Body.class).notes());
            } finally {
                RequestContextHolder.resetRequestAttributes();
            }
        });
        var form = new MockHttpServletRequest("POST", "/resource");
        form.setContentType("application/x-www-form-urlencoded");
        form.addParameter("notes", "<b>y</b>");
        filter(properties).doFilter(form, new MockHttpServletResponse(), (wrapped, response) -> seen.add(wrapped.getParameter("notes")));
        return seen;
    }

    // The only switch is SecurityProperties: RequestWrapperFilter sets the request attribute the
    // JSON deserializer checks, so the mapper itself needs no flag.
    private static JacksonConfig xssEnabledJackson() {
        return new JacksonConfig();
    }

    private RequestWrapperFilter filter(SecurityProperties properties) {
        return new RequestWrapperFilter(properties,
                new com.alpha.framework.util.ServletJsonWriter(new JacksonConfig().jsonMapper()));
    }

    record Body(String newPassword, String notes) {
    }
}
