package com.alpha.framework.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTML 标签剥离工具（线性时间，输出不含可执行标签，不闭合的 {@code <} 原样保留）。
 * <p>
 * 全局入参剥离默认关闭（{@code security.xss-enabled=false}，D29）：主防线是前端输出转义与 CSP，
 * 全局剥离会改写正常文本（如 {@code List<String>}）。需要以 HTML 渲染的字段应在业务层显式调用本工具。
 */
public final class XssCleaner {

    public static final String ENABLED_REQUEST_ATTRIBUTE = XssCleaner.class.getName() + ".enabled";

    /** 清洗轮数上限：足以拆掉 {@code <<b>script>} 这类拆分重组，又保证总耗时线性 */
    private static final int MAX_PASSES = 3;

    private static final Pattern RAW_TEXT_OPEN = Pattern.compile("<\\s*+(script|style)\\b[^<>]*+>", Pattern.CASE_INSENSITIVE);

    private static final Pattern SCRIPT_CLOSE = Pattern.compile("<\\s*+/\\s*+script\\b[^<>]*+>", Pattern.CASE_INSENSITIVE);

    private static final Pattern STYLE_CLOSE = Pattern.compile("<\\s*+/\\s*+style\\b[^<>]*+>", Pattern.CASE_INSENSITIVE);

    /** 完整标签：'<' + 可选 '/' + 字母或 '!'/'?' + 非尖括号字符 + '>'；另含空结束标签 {@code </>} */
    private static final Pattern COMPLETE_TAG = Pattern.compile("</?[a-zA-Z!?][^<>]*+>|</>");

    private XssCleaner() {
    }

    /**
     * 去除 HTML 标签，保留文本。
     * <p>
     * 依次去掉 script/style 整块（含其内容）、HTML 注释、完整标签；未闭合的 '<'（如 {@code if a<b then c}）
     * 不构成标签，原样保留；实体不解码、普通文本不转义。每轮为线性扫描，最多 {@value #MAX_PASSES} 轮，
     * 之后若仍有标签开头位于某个 '>' 之前，或残留标签开头而原文另有标签开头（疑似被截断的标签属性，
     * 如 {@code <img onerror=... x=<b>} 剥掉 {@code <b>} 后剩下无 '>' 的 {@code <img}），把全部 '<' 转义为 {@code &lt;}。
     * 原文只有一个未闭合的标签开头时与普通文本无法区分，原样保留。
     * 已知文本损失：形如完整标签的普通文本会被去掉（{@code List<String> x} → {@code List x}）。
     */
    public static String clean(String field, String value) {
        if (value == null || value.isBlank() || isPasswordField(field) || value.indexOf('<') < 0) {
            return value;
        }
        String cleaned = value;
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            String next = stripTags(cleaned);
            if (next.equals(cleaned)) {
                break;
            }
            cleaned = next;
        }
        boolean residualOpener = countTagOpeners(cleaned) > 0 && countTagOpeners(value) > 1;
        return residualOpener || hasTagOpenerBeforeLastGreaterThan(cleaned) ? cleaned.replace("<", "&lt;") : cleaned;
    }

    /** 统计标签开头（'<' 紧跟字母、'/'、'!'、'?'），数到 2 即止；单次线性扫描 */
    private static int countTagOpeners(String value) {
        int count = 0;
        for (int i = 0; i + 1 < value.length() && count < 2; i++) {
            if (value.charAt(i) == '<' && isTagStart(value.charAt(i + 1))) {
                count++;
            }
        }
        return count;
    }

    /**
     * 剩余文本里若有标签开头（'<' 紧跟字母、'/'、'!'、'?'）出现在最后一个 '>' 之前，浏览器可能把它解析成标签
     * （如属性里藏 '<' 的 {@code <img onerror=... x=<>}），此时整体转义；单次线性扫描。
     */
    private static boolean hasTagOpenerBeforeLastGreaterThan(String value) {
        int lastGreaterThan = value.lastIndexOf('>');
        for (int i = 0; i + 1 < lastGreaterThan; i++) {
            if (value.charAt(i) == '<' && isTagStart(value.charAt(i + 1))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTagStart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '/' || c == '!' || c == '?';
    }

    private static String stripTags(String value) {
        return COMPLETE_TAG.matcher(removeComments(removeRawTextBlocks(value))).replaceAll("");
    }

    /**
     * 去掉 script/style 开标签到对应闭标签的整块；没有闭标签的开标签留给 COMPLETE_TAG 去掉。
     * 闭标签查找位置单调前进，某类闭标签找不到后不再为该类查找，整体线性。
     */
    private static String removeRawTextBlocks(String value) {
        Matcher open = RAW_TEXT_OPEN.matcher(value);
        Matcher scriptClose = SCRIPT_CLOSE.matcher(value);
        Matcher styleClose = STYLE_CLOSE.matcher(value);
        boolean scriptClosable = true;
        boolean styleClosable = true;
        StringBuilder out = new StringBuilder(value.length());
        int copied = 0;
        int from = 0;
        while (open.find(from)) {
            boolean script = "script".equalsIgnoreCase(open.group(1));
            Matcher close = script ? scriptClose : styleClose;
            if ((script ? scriptClosable : styleClosable) && close.find(open.end())) {
                out.append(value, copied, open.start());
                copied = close.end();
                from = close.end();
            } else {
                if (script) {
                    scriptClosable = false;
                } else {
                    styleClosable = false;
                }
                from = open.end();
            }
        }
        return out.append(value, copied, value.length()).toString();
    }

    /** 去掉完整的 {@code <!-- … -->}；不闭合的注释开头留给 COMPLETE_TAG 处理 */
    private static String removeComments(String value) {
        StringBuilder out = new StringBuilder(value.length());
        int copied = 0;
        int start = value.indexOf("<!--");
        while (start >= 0) {
            int end = value.indexOf("-->", start + 4);
            if (end < 0) {
                break;
            }
            out.append(value, copied, start);
            copied = end + 3;
            start = value.indexOf("<!--", copied);
        }
        return out.append(value, copied, value.length()).toString();
    }

    private static boolean isPasswordField(String field) {
        return field != null && field.toLowerCase(Locale.ROOT).contains("password");
    }
}
