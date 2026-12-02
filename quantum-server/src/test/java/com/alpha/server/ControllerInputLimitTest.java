package com.alpha.server;

import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Collection;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 批量删除类接口的 id 列表是用户输入边界：上限 500（Spring MVC 内置方法校验，违规由全局异常处理映射为 400）。
 */
class ControllerInputLimitTest {

    @Test
    void batchDeleteIdListsAreCappedAt500() throws Exception {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        var checked = new ArrayList<String>();
        for (var candidate : scanner.findCandidateComponents("com.alpha")) {
            Class<?> controller = Class.forName(candidate.getBeanClassName());
            if (controller.isMemberClass()) {
                // 测试里内嵌的示例控制器
                continue;
            }
            for (Method method : controller.getDeclaredMethods()) {
                if (!method.isAnnotationPresent(DeleteMapping.class)) {
                    continue;
                }
                for (Parameter parameter : method.getParameters()) {
                    if (!Collection.class.isAssignableFrom(parameter.getType())) {
                        continue;
                    }
                    String name = controller.getSimpleName() + "." + method.getName();
                    Size size = parameter.getAnnotation(Size.class);
                    assertThat(size).as(name + " 缺少 @Size").isNotNull();
                    assertThat(size.max()).as(name).isEqualTo(500);
                    checked.add(name);
                }
            }
        }
        assertThat(checked).contains("SysUserController.remove", "SysRoleController.remove", "SysDictController.removeType",
                "SysDictController.removeData", "SysOperLogController.remove", "SysLoginLogController.remove",
                "FileController.deleteByIds");
    }
}
