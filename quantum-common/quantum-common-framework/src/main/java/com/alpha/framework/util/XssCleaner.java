package com.alpha.framework.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
     * 之后若仍能拼出完整标签，把剩余 '<' 转义为 {@code &lt;}。
     */
    public static String clean(String field, String value) {
        if (value == null || value.isBlank() || isPasswordField(field) || value.indexOf('<') < 0) {
            return value;
        }
        String cleaned = value;
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            String next = stripTags(cleaned);
            if (next.equals(cleaned)) {
                return cleaned;
            }
            cleaned = next;
        }
        return COMPLETE_TAG.matcher(cleaned).find() ? cleaned.replace("<", "&lt;") : cleaned;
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
