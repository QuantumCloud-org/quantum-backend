package com.alpha.framework.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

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
            "<img src=x onerror=alert(1)",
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
}
