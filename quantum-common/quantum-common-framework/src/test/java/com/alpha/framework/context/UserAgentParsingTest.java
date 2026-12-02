package com.alpha.framework.context;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserAgentParsingTest {

    private static final String CHROME_ON_WINDOWS = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static final String SAFARI_ON_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 "
            + "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void parsesDesktopBrowserAndOs() {
        UserContext.setUserAgent(CHROME_ON_WINDOWS);
        var ua = UserContext.getParsedUserAgent();
        assertThat(UserContext.getUserAgent()).isEqualTo(CHROME_ON_WINDOWS);
        assertThat(ua.getBrowser().getName()).isEqualTo("Chrome");
        assertThat(ua.getVersion()).isEqualTo("120.0.0.0");
        assertThat(ua.getOs().getName()).isEqualTo("Windows 10 or Windows Server 2016");
        assertThat(ua.isMobile()).isFalse();
    }

    @Test
    void parsesMobileBrowserAndOs() {
        UserContext.setUserAgent(SAFARI_ON_IPHONE);
        var ua = UserContext.getParsedUserAgent();
        assertThat(ua.getBrowser().getName()).isEqualTo("Safari");
        assertThat(ua.getOs().getName()).isEqualTo("iPhone");
        assertThat(ua.isMobile()).isTrue();
    }

    @Test
    void blankUserAgentIsKeptRawButNotParsed() {
        UserContext.setUserAgent("  ");
        assertThat(UserContext.getUserAgent()).isEqualTo("  ");
        assertThat(UserContext.getParsedUserAgent()).isNull();

        UserContext.setUserAgent(null);
        assertThat(UserContext.getUserAgent()).isNull();
        assertThat(UserContext.getParsedUserAgent()).isNull();
    }
}
