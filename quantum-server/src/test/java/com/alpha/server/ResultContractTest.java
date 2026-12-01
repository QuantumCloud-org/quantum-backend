package com.alpha.server;

import com.alpha.framework.entity.Result;
import com.alpha.mcp.controller.McpController;
import com.alpha.mcp.controller.OAuthMetadataController;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 统一响应契约：ResponseAdvice 已删除，所有接口必须显式返回 Result（或 ResponseEntity / 写 HttpServletResponse 的 void 下载导出）。
 * MCP 协议端点返回协议原始 JSON，按类白名单放行。
 */
class ResultContractTest {

    private static final Set<Class<?>> MCP_PROTOCOL_CONTROLLERS = Set.of(McpController.class, OAuthMetadataController.class);

    @Test
    void autoWrapAdviceIsGone() {
        assertThatThrownBy(() -> Class.forName("com.alpha.framework.advice.ResponseAdvice"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.alpha.framework.advice.NoResultWrap"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void everyMappingReturnsAnExplicitResponseType() throws ClassNotFoundException {
        List<Class<?>> controllers = restControllers();
        assertThat(controllers).contains(McpController.class).hasSizeGreaterThan(10);

        List<String> violations = new ArrayList<>();
        int mappings = 0;
        for (Class<?> controller : controllers) {
            for (Method method : controller.getDeclaredMethods()) {
                if (!AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) {
                    continue;
                }
                mappings++;
                if (!allowed(controller, method)) {
                    violations.add(controller.getSimpleName() + "#" + method.getName() + " -> " + method.getReturnType().getSimpleName());
                }
            }
        }
        assertThat(mappings).isGreaterThan(70);
        assertThat(violations).isEmpty();
    }

    private static boolean allowed(Class<?> controller, Method method) {
        Class<?> type = method.getReturnType();
        if (Result.class.isAssignableFrom(type) || ResponseEntity.class.isAssignableFrom(type)) {
            return true;
        }
        if (type == void.class) {
            return Arrays.asList(method.getParameterTypes()).contains(HttpServletResponse.class);
        }
        return MCP_PROTOCOL_CONTROLLERS.contains(controller);
    }

    private static List<Class<?>> restControllers() throws ClassNotFoundException {
        // MCP 控制器带 @ConditionalOnProperty(ai.mcp.enabled)，开启后才会被扫描到
        var scanner = new ClassPathScanningCandidateComponentProvider(false, new MockEnvironment().withProperty("ai.mcp.enabled", "true"));
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<Class<?>> classes = new ArrayList<>();
        for (BeanDefinition bd : scanner.findCandidateComponents("com.alpha")) {
            classes.add(Class.forName(bd.getBeanClassName()));
        }
        return classes;
    }
}
