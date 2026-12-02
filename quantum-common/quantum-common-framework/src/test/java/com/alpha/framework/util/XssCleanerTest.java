package com.alpha.framework.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class XssCleanerTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "hello world",
            "张三 & 李四",
            "x > y",
            "  leading and trailing  ",
            "line1\nline2\r\nline3\ttab",
            "Tom's \"quote\"",
            "a\u00a0b",
            "emoji 😀",
            "%3Cscript%3Ealert(1)%3C/script%3E",
    })
    void plainTextIsUnchanged(String value) {
        assertThat(XssCleaner.clean("remark", value)).isEqualTo(value);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "&lt;script&gt;alert(1)&lt;/script&gt;",
            "&amp; &copy; &#60;",
    })
    void entitiesAreKeptVerbatimAndNeverDecodedIntoTags(String value) {
        assertThat(XssCleaner.clean("remark", value)).isEqualTo(value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1 < 2 > 0", "a < b and c > d", "price<100&&qty>5"})
    void comparisonOperatorsInTextSurvive(String value) {
        assertThat(XssCleaner.clean("remark", value)).isEqualTo(value);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<b>bold</b>|bold",
            "<p>para</p><p>two</p>|paratwo",
            "<br/>x|x",
            "<div onclick=\"alert(1)\">hi</div>|hi",
            "<a href=\"javascript:alert(1)\">x</a>|x",
            "<a href=\"jav&#x09;ascript:alert(1)\">click</a>|click",
            "<textarea><b>x</b></textarea>|x",
            "a<!x>b|ab",
    })
    void tagsAreStrippedAndTextKept(String input, String expected) {
        assertThat(XssCleaner.clean("remark", input)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<script>alert(1)</script>",
            "<SCRIPT>alert(1)</SCRIPT>",
            "<ScRiPt>alert(1)</sCrIpT>",
            "<img src=x onerror=alert(1)>",
            "<svg onload=alert(1)>",
            "<svg><script>alert(1)</script></svg>",
            "<math><mtext><table><mglyph><style><img src=x onerror=alert(1)>",
            "<iframe src=javascript:alert(1)></iframe>",
            "<<b>script>alert(1)<</b>/script>",
            "<!-- <script>x</script> -->",
            "<?php echo 1 ?>",
            "</>",
    })
    void attackVectorsLeaveNothingExecutable(String input) {
        assertThat(XssCleaner.clean("remark", input)).isEmpty();
    }

    @Test
    void scriptAndStyleBodiesAreDropped() {
        assertThat(XssCleaner.clean("remark", "<style>body{}</style>text")).isEqualTo("text");
    }

    @Test
    void nestedSplitTagsDoNotReassembleIntoATag() {
        assertThat(XssCleaner.clean("remark", "<scr<script>ipt>alert(1)</script>")).doesNotContain("<script");
    }

    @Test
    void passwordFieldsAndBlankValuesAreUntouched() {
        assertThat(XssCleaner.clean("newPassword", "<b>p@ss</b>")).isEqualTo("<b>p@ss</b>");
        assertThat(XssCleaner.clean("PASSWORD", "<b>")).isEqualTo("<b>");
        assertThat(XssCleaner.clean("remark", null)).isNull();
        assertThat(XssCleaner.clean("remark", "   ")).isEqualTo("   ");
        assertThat(XssCleaner.clean(null, "<b>x</b>")).isEqualTo("x");
    }

    /** 浏览器会执行的完整标签：'<' 紧跟字母 / '/' / '!' / '?'，且之后有 '>' 闭合。 */
    private static final Pattern COMPLETE_TAG = Pattern.compile("<\\s*/?\\s*[a-zA-Z!?][^<>]*>");

    private static final Duration LINEAR_BUDGET = Duration.ofMillis(500);

    @ParameterizedTest
    @ValueSource(strings = {"if a<b then c", "x<y and z", "{\"k\":\"<v\"}", "a<b"})
    void unclosedTagOpenersStayAsText(String value) {
        assertThat(XssCleaner.clean("remark", value)).isEqualTo(value);
    }

    @Test
    void unclosedEventHandlerTagNeverFormsACompleteTag() {
        assertThat(COMPLETE_TAG.matcher(XssCleaner.clean("remark", "<img src=x onerror=alert(1)")).find()).isFalse();
    }

    @Test
    void reassembledSplitTagIsRemoved() {
        assertThat(XssCleaner.clean("remark", "<<b>script>alert(1)<</b>/script>")).doesNotContain("<script");
    }

    @Test
    void deeplyNestedReassemblyFinishesLinearlyAndLeavesNoTag() {
        String input = "<<b>".repeat(64000) + "x" + "b>".repeat(64000);
        String cleaned = assertTimeoutPreemptively(LINEAR_BUDGET, () -> XssCleaner.clean("remark", input));
        assertThat(COMPLETE_TAG.matcher(cleaned).find()).isFalse();
    }

    @Test
    void openerFloodFinishesLinearlyAndLeavesNoTag() {
        String input = "<".repeat(64000) + "b>" + "b>".repeat(64000);
        String cleaned = assertTimeoutPreemptively(LINEAR_BUDGET, () -> XssCleaner.clean("remark", input));
        assertThat(COMPLETE_TAG.matcher(cleaned).find()).isFalse();
    }

    /** 每个清洗阶段都喂一份针对它的 ~400KB 输入，须线性完成。 */
    @ParameterizedTest
    @ValueSource(strings = {"<script", "<script>", "< /script", "<style x", "<!--", "<a", "</", "<!", "<?", "<\t"})
    void everyStageIsLinearOnAdversarialRepetition(String unit) {
        String input = unit.repeat(400_000 / unit.length());
        String cleaned = assertTimeoutPreemptively(LINEAR_BUDGET, () -> XssCleaner.clean("remark", input));
        assertThat(COMPLETE_TAG.matcher(cleaned).find()).isFalse();
    }

    /** 输出中不得有 '<'+字母//!/? 出现在任意 '>' 之前（浏览器可能把它解析成标签） */
    private static boolean hasTagOpenerBeforeAGreaterThan(String value) {
        int lastGt = value.lastIndexOf('>');
        return Pattern.compile("<[A-Za-z/!?]").matcher(value.substring(0, Math.max(lastGt, 0))).find();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<img src=x onerror=alert(1) x=<>",
            "<svg onload=alert(1) <>",
            "<img src=x onerror=alert(1)//<>",
            "<a href=javascript:alert(1) <>click</a>",
    })
    void tagsHidingALessThanInsideTheirAttributesAreNeutralized(String input) {
        assertThat(hasTagOpenerBeforeAGreaterThan(XssCleaner.clean("remark", input))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"x <= 5", "if a<b then c", "{\"k\":\"<v\"}", "1 < 2 > 0"})
    void plainTextWithLessThanIsNotEscaped(String value) {
        assertThat(XssCleaner.clean("remark", value)).isEqualTo(value);
    }

    /** 剥掉藏 '<' 的属性后残留的开标签没有 '>'，拼接进页面会被后续 '>' 闭合，须整体转义 */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<img src=x onerror=alert(1) x=<b>|&lt;img src=x onerror=alert(1) x=",
            "a<img src=x onerror=alert(1) then <i>c</i>|a&lt;img src=x onerror=alert(1) then c",
            "<svg onload=alert(1) <x|&lt;svg onload=alert(1) &lt;x",
    })
    void residualTagOpenerAlongsideAnotherOpenerIsEscaped(String input, String expected) {
        assertThat(XssCleaner.clean("remark", input)).isEqualTo(expected).doesNotContain("<img", "<svg");
    }

    /**
     * 取舍（有意接受）：原文只有一个开标签且未闭合时与 {@code if a<b then c} 无法区分，原样保留；
     * 原文另有开标签时（疑似被截断的标签属性）才整体转义，代价是夹杂标签的文本里的 {@code a<b} 也被转义。
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "<img src=x onerror=alert(1)|<img src=x onerror=alert(1)",
            "if a<b then <i>c</i>|if a&lt;b then c",
    })
    void loneUnclosedOpenerIsKeptAndMixedMarkupIsEscapedAsDocumented(String input, String expected) {
        assertThat(XssCleaner.clean("remark", input)).isEqualTo(expected);
    }

    /** 已知文本损失（有意接受）：形如完整标签的普通文本会被当作标签去掉。 */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "a<b && c>d|ad",
            "List<String> x|List x",
    })
    void textShapedLikeACompleteTagIsStrippedAsDocumented(String input, String expected) {
        assertThat(XssCleaner.clean("remark", input)).isEqualTo(expected);
    }

    @Test
    void twoMegabyteAdversarialInputsStayLinear() {
        int n = 1 << 20;
        for (String input : new String[]{
                "<<b>".repeat(n / 4) + "x" + "b>".repeat(n / 4),
                "<".repeat(n) + "b>" + "b>".repeat(n / 2),
                "<a x=<>".repeat(n / 7 * 2),
                "<script".repeat(n / 7 * 2) + ">"}) {
            String cleaned = assertTimeoutPreemptively(LINEAR_BUDGET, () -> XssCleaner.clean("remark", input));
            assertThat(hasTagOpenerBeforeAGreaterThan(cleaned)).isFalse();
        }
    }
}
