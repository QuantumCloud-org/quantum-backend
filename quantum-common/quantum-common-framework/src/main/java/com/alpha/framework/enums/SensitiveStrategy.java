package com.alpha.framework.enums;

import lombok.AllArgsConstructor;

import java.util.function.Function;

/**
 * 脱敏策略枚举
 * <p>
 * 定义了常见的隐私数据脱敏规则
 */
@AllArgsConstructor
public enum SensitiveStrategy {

    /**
     * 中文名：只显示第一个汉字，其他隐藏为2个星号
     * 例：李雷 -> 李**，张三丰 -> 张**
     */
    CHINESE_NAME(s -> hide(s, 1, s.length())),

    /**
     * 身份证号：保留前4位，后4位，中间用星号替换
     * 例：110101199003073838 -> 1101**********3838
     */
    ID_CARD(s -> hide(s, 4, s.length() - 4)),

    /**
     * 手机号：保留前3位，后4位，中间4位用星号替换
     * 例：13812345678 -> 138****5678
     */
    PHONE(s -> hide(s, 3, s.length() - 4)),

    /**
     * 固定电话：保留前4位，后2位
     * 例：010-12345678 -> 010-******78
     */
    FIXED_PHONE(s -> hide(s, 4, s.length() - 2)),

    /**
     * 地址：只显示到第8位，后面全部隐藏
     * 例：北京市海淀区中关村大街1号 -> 北京市海淀区****
     */
    ADDRESS(s -> hide(s, 8, s.length())),

    /**
     * 电子邮箱：邮箱前缀仅显示第一个字符，前缀其他隐藏，后缀保持不变
     * 例：zhangsan@163.com -> z*******@163.com
     */
    EMAIL(SensitiveStrategy::email),

    /**
     * 银行卡：保留前4位，后4位
     * 例：6222600000001234 -> 6222********1234
     */
    BANK_CARD(SensitiveStrategy::bankCard),

    /**
     * 密码：全部字符隐藏为6个星号
     * 例：123456 -> ******
     */
    PASSWORD(s -> "******"),

    /**
     * 自定义：不处理（备用）
     */
    NONE(s -> s);

    /**
     * 脱敏处理函数
     */
    private final Function<String, String> desensitizer;

    /**
     * 执行脱敏
     *
     * @param value 原始值
     * @return 脱敏后的值
     */
    public String desensitize(String value) {
        if (value == null || value.chars().allMatch(SensitiveStrategy::isBlankChar)) {
            return value;
        }
        return desensitizer.apply(value);
    }

    /**
     * 按码点把 [start, end) 替换为 '*'；end 超长截到末尾，start 越界或大于 end 时原样返回（与 hutool StrUtil.hide 一致）
     */
    private static String hide(String value, int start, int end) {
        int[] codePoints = value.codePoints().toArray();
        int limit = Math.min(end, codePoints.length);
        if (start > codePoints.length || start > limit) {
            return value;
        }
        StringBuilder masked = new StringBuilder(value.length());
        for (int i = 0; i < codePoints.length; i++) {
            if (i >= start && i < limit) {
                masked.append('*');
            } else {
                masked.appendCodePoint(codePoints[i]);
            }
        }
        return masked.toString();
    }

    /**
     * 邮箱前缀仅留首字符；'@' 位置按 char 下标、隐藏按码点（与 hutool DesensitizedUtil.email 一致）
     */
    private static String email(String value) {
        int at = value.indexOf('@');
        if (at <= 1) {
            return value;
        }
        return hide(value, 1, at);
    }

    /**
     * 去空白后保留前 4 位与末段（长度 %4，整除时取 4），中间每 4 个星号一组以空格分隔（与 hutool DesensitizedUtil.bankCard 一致）
     */
    private static String bankCard(String value) {
        StringBuilder digits = new StringBuilder(value.length());
        value.chars().filter(c -> !isBlankChar(c)).forEach(c -> digits.append((char) c));
        String cardNo = digits.toString();
        if (cardNo.length() < 9) {
            return cardNo;
        }
        int length = cardNo.length();
        int endLength = length % 4 == 0 ? 4 : length % 4;
        int midLength = length - 4 - endLength;
        StringBuilder masked = new StringBuilder(cardNo.substring(0, 4));
        for (int i = 0; i < midLength; i++) {
            if (i % 4 == 0) {
                masked.append(' ');
            }
            masked.append('*');
        }
        return masked.append(' ').append(cardNo, length - endLength, length).toString();
    }

    /**
     * 空白字符判定，沿用 hutool CharUtil.isBlankChar 的字符集（含全角空格、NBSP、BOM、零宽非连接符等）
     */
    private static boolean isBlankChar(int c) {
        return Character.isWhitespace(c)
                || Character.isSpaceChar(c)
                || c == 0xFEFF
                || c == 0x202A
                || c == 0x0000
                || c == 0x3164
                || c == 0x2800
                || c == 0x200C
                || c == 0x180E;
    }
}