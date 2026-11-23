package com.redstat.plugin.capture;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DomainUtilTest {

    @Test
    void nullBlankAndWhitespaceAreRejected() {
        assertNull(DomainUtil.normalize(null));
        assertNull(DomainUtil.normalize(""));
        assertNull(DomainUtil.normalize("   "));
        assertNull(DomainUtil.normalize("my host"));
    }

    @Test
    void uppercaseTrailingDotAndPort() {
        // Exact example from the ingest contract.
        assertEquals("vote-site.example.com", DomainUtil.normalize("Vote-Site.Example.COM:25565."));
        assertEquals("vote-site.example.com", DomainUtil.normalize("VOTE-SITE.EXAMPLE.COM."));
        assertEquals("example.com", DomainUtil.normalize("example.com:25565"));
        assertEquals("example.com", DomainUtil.normalize("example.com..."));
    }

    @Test
    void ipv6IshInputKeepsTheAddress() {
        assertEquals("2001:db8::1", DomainUtil.normalize("[2001:DB8::1]:25565."));
        assertEquals("::1", DomainUtil.normalize("[::1]"));
        assertEquals("2001:db8::1", DomainUtil.normalize("2001:db8::1"));
    }

    @Test
    void schemeUserinfoPathAndQueryAreDropped() {
        assertEquals("example.com", DomainUtil.normalize("https://user:pass@Example.COM:443/path?x=1"));
        assertEquals("example.com", DomainUtil.normalize("Example.COM/path"));
    }
}
