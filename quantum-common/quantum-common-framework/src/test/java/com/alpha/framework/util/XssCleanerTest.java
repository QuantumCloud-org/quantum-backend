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
}
