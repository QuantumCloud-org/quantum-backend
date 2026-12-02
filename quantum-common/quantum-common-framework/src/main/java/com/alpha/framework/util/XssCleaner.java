package com.alpha.framework.util;

import org.jsoup.Jsoup;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;

import java.util.Locale;

public final class XssCleaner {

    public static final String ENABLED_REQUEST_ATTRIBUTE = XssCleaner.class.getName() + ".enabled";

    private static final Cleaner STRIP_ALL_TAGS = new Cleaner(Safelist.none());

    private XssCleaner() {
    }

    /**
     * 去除全部 HTML 标签，保留文本。
     * <p>
     * 按 HTML5 规范解析（与浏览器一致），script/style 内容随标签丢弃；
     * 输入中的实体（如 {@code &lt;}）原样保留、不解码成标签，普通文本（含 {@code <}、{@code &}）不做实体转义。
     * 重复清洗到不再变化，防止 {@code <<b>script>} 这类拆分标签在去标签后重新拼出标签。
     */
    public static String clean(String field, String value) {
        if (value == null || value.isBlank() || isPasswordField(field)) {
            return value;
        }
        String cleaned = stripTags(value);
        for (String previous = value; !cleaned.equals(previous); ) {
            previous = cleaned;
            cleaned = stripTags(previous);
        }
        return cleaned;
    }

    private static String stripTags(String value) {
        // 先转义 &，使解析器把输入里的实体当作字面文本，wholeText 取回时即为原文
        return STRIP_ALL_TAGS.clean(Jsoup.parseBodyFragment(value.replace("&", "&amp;"))).body().wholeText();
    }

    private static boolean isPasswordField(String field) {
        return field != null && field.toLowerCase(Locale.ROOT).contains("password");
    }
}
