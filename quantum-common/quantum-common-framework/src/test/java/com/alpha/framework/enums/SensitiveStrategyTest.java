package com.alpha.framework.enums;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 期望值取自 hutool 5.8.48 StrUtil.hide / DesensitizedUtil 的实际输出，锁定替换前后行为一致。 */
class SensitiveStrategyTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "CHINESE_NAME|李雷|李*",
            "CHINESE_NAME|张三丰|张**",
            "CHINESE_NAME|李|李",
            "CHINESE_NAME|😀李|😀*",
            "ID_CARD|110101199003073838|1101**********3838",
            "ID_CARD|12345678|12345678",
            "ID_CARD|1234567|1234567",
            "PHONE|13812345678|138****5678",
            "PHONE|123|123",
            "FIXED_PHONE|010-12345678|010-******78",
            "ADDRESS|北京市海淀区中关村大街1号|北京市海淀区中关*****",
            "ADDRESS|北京|北京",
            "EMAIL|zhangsan@163.com|z*******@163.com",
            "EMAIL|ab@b.com|a*@b.com",
            "EMAIL|a@b.com|a@b.com",
            "EMAIL|@x.com|@x.com",
            "EMAIL|noat|noat",
            "EMAIL|😀😀@x.com|😀***.com",
            "BANK_CARD|6222600000001234|6222 **** **** 1234",
            "BANK_CARD|62226000000012345|6222 **** **** **** 5",
            "BANK_CARD|622260000|6222 **** 0",
            "BANK_CARD|62226000|62226000",
            "BANK_CARD|6222 6000 0000 1234 5|6222 **** **** **** 5",
            "BANK_CARD|6222 60000000012|6222 **** **** 012",
            "PASSWORD|123456|******",
            "NONE|13812345678|13812345678",
    })
    void masksLikeHutool(SensitiveStrategy strategy, String value, String expected) {
        assertThat(strategy.desensitize(value)).isEqualTo(expected);
    }

    @Test
    void bankCardDropsEveryBlankCharBeforeMasking() {
        assertThat(SensitiveStrategy.BANK_CARD.desensitize("6222\u00a06000\t0000\u30001234")).isEqualTo("6222 **** **** 1234");
        assertThat(SensitiveStrategy.BANK_CARD.desensitize(" 1234 5678 9 ")).isEqualTo("1234 **** 9");
    }

    @ParameterizedTest
    @EnumSource(SensitiveStrategy.class)
    void blankValuesPassThrough(SensitiveStrategy strategy) {
        assertThat(strategy.desensitize(null)).isNull();
        assertThat(strategy.desensitize("")).isEmpty();
        assertThat(strategy.desensitize(" \t")).isEqualTo(" \t");
        assertThat(strategy.desensitize("\u00a0\u3000\ufeff")).isEqualTo("\u00a0\u3000\ufeff");
    }
}
