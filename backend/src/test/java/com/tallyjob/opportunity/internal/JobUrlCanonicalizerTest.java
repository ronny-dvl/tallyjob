package com.tallyjob.opportunity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class JobUrlCanonicalizerTest {

    @Test
    void lowercasesSchemeAndHostRemovesDefaultPortsFragmentAndTrailingSlashes() {
        assertThat(JobUrlCanonicalizer.canonicalize("HTTPS://WWW.Indeed.COM:443/viewjob///#details"))
                .isEqualTo("https://www.indeed.com/viewjob");
        assertThat(JobUrlCanonicalizer.canonicalize("HTTP://Example.Invalid:80/jobs/1/"))
                .isEqualTo("http://example.invalid/jobs/1");
        assertThat(JobUrlCanonicalizer.canonicalize("https://Example.Invalid:8443/jobs/1/"))
                .isEqualTo("https://example.invalid:8443/jobs/1");
        assertThat(JobUrlCanonicalizer.canonicalize("https://Example.Invalid/"))
                .isEqualTo("https://example.invalid");
    }

    @Test
    void stripsKnownTrackingParamsAndKeepsIdentifierParamsSortedDeterministically() {
        String a = JobUrlCanonicalizer.canonicalize(
                "https://br.indeed.com/viewjob?utm_source=email&vjk=abc&fbclid=1&jk=123&gclid=2&mc_cid=3&mc_eid=4&trk=5&trkInfo=6&refId=7&trackingId=8"
        );
        String b = JobUrlCanonicalizer.canonicalize(
                "https://br.indeed.com/viewjob?jk=123&UTM_MEDIUM=social&vjk=abc"
        );
        assertThat(a).isEqualTo("https://br.indeed.com/viewjob?jk=123&vjk=abc");
        assertThat(b).isEqualTo(a);
    }

    @Test
    void returnsNullForBlankInvalidNonHttpOrOversizeUrls() {
        assertThat(JobUrlCanonicalizer.canonicalize(null)).isNull();
        assertThat(JobUrlCanonicalizer.canonicalize("   ")).isNull();
        assertThat(JobUrlCanonicalizer.canonicalize("not a valid url")).isNull();
        assertThat(JobUrlCanonicalizer.canonicalize("ftp://example.invalid/job/1")).isNull();
        assertThat(JobUrlCanonicalizer.canonicalize("https://example.invalid/" + "a".repeat(2040))).isNull();
    }
}
