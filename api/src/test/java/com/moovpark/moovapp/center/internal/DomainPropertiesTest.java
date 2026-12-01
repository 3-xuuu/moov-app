package com.moovpark.moovapp.center.internal;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DomainPropertiesTest {

    @Test
    void blankEntriesFromATrailingCommaAreDroppedSoAnEmptyListStaysDisabled() {
        assertThat(new DomainProperties(List.of(""), "domains.app.moovpark.com", false).enabled()).isFalse();
        DomainProperties props = new DomainProperties(List.of(" 203.0.113.10 ", ""), "domains.app.moovpark.com", false);
        assertThat(props.publicIps()).containsExactly("203.0.113.10");
        assertThat(props.enabled()).isTrue();
        assertThat(new DomainProperties(List.of(), "x", true).enabled()).as("dev bỏ kiểm DNS").isTrue();
    }

    @Test
    void ipv6IsComparedInItsCanonicalFormSoCompressedAndFullAreTheSameAddress() {
        DomainProperties props = new DomainProperties(List.of("2001:db8::1", "203.0.113.10"), "x", false);

        assertThat(props.normalizedIps()).contains(DomainProperties.normalizeQuiet("2001:db8:0:0:0:0:0:1"), "203.0.113.10");
        assertThat(props.normalizedIps().contains(DomainProperties.normalizeQuiet("2001:0db8:0000:0000:0000:0000:0000:0001"))).isTrue();
        assertThat(DomainProperties.normalizeQuiet("fe80::1%eth0")).as("kết quả phân giải có phạm vi: giữ nguyên, không ném lỗi").isEqualTo("fe80::1%eth0");
    }

    @Test
    void aConfiguredValueThatIsNotAnIpFailsAtStartup() {
        assertThatThrownBy(() -> new DomainProperties(List.of("vm.example.com"), "x", false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DomainProperties(List.of("203.0.113.999"), "x", false)).isInstanceOf(IllegalArgumentException.class);
    }
}
