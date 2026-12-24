package top.srcrs;

import org.junit.Test;

import java.net.URI;

import static org.junit.Assert.assertEquals;

public class TiebaClientTest {

    @Test
    public void everyCredentialBearingEndpointUsesHttps() {
        for (String url : new String[]{TiebaClient.TBS_URL, TiebaClient.LIKE_URL, TiebaClient.SIGN_URL}) {
            assertEquals("所有携带 BDUSS 的接口必须使用 HTTPS: " + url, "https", URI.create(url).getScheme());
        }
    }

    @Test
    public void tbsUsesMobileHttpsHostThatDoesNotRedirectToPlainHttp() {
        URI tbs = URI.create(TiebaClient.TBS_URL);
        assertEquals("c.tieba.baidu.com", tbs.getHost());
        assertEquals("/dc/common/tbs", tbs.getPath());
        assertEquals("https", tbs.getScheme());
    }
}
