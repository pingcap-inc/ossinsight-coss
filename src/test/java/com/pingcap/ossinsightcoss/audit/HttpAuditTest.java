package com.pingcap.ossinsightcoss.audit;

import com.pingcap.ossinsightcoss.Config;
import com.pingcap.ossinsightcoss.controller.ManuallyController;
import com.pingcap.ossinsightcoss.controller.VersionController;
import com.pingcap.ossinsightcoss.interval.DevBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class HttpAuditTest {
    private static final String TOKEN = "test-fixture-credential";
    private final Config config = new Config();
    private final DevBuilder builder = mock(DevBuilder.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        ManuallyController manual = new ManuallyController();
        ReflectionTestUtils.setField(manual, "config", config);
        ReflectionTestUtils.setField(manual, "devBuilder", builder);
        mvc = MockMvcBuilders.standaloneSetup(manual, new VersionController()).addFilters(new HttpAuditFilter()).build();
    }

    private String audit(CapturedOutput output) {
        return String.join("\n", output.getAll().lines().filter(s -> s.contains("event=http_access")).toList());
    }

    @Test
    void recordsOperatorResultsAndRejectsWithNoConfiguredCredential(CapturedOutput output) throws Exception {
        mvc.perform(post("/manually").header("X-Admin-Token", TOKEN)).andExpect(status().isForbidden());
        config.setAdminToken(TOKEN);
        mvc.perform(post("/manually")).andExpect(status().isForbidden());
        mvc.perform(post("/manually").header("X-Admin-Token", "wrong-fixture")).andExpect(status().isForbidden());
        mvc.perform(post("/manually").header("X-Admin-Token", TOKEN)).andExpect(status().isOk());
        mvc.perform(get("/manually")).andExpect(status().isMethodNotAllowed());
        verify(builder).addDevMonthlyDataTaskToStack();
        assertThat(audit(output)).contains("method=POST route=/manually peer=127.0.0.1 actor=anonymous status=403",
                "method=POST route=/manually peer=127.0.0.1 actor=operator status=200",
                "method=GET route=/manually peer=127.0.0.1 actor=anonymous status=405").doesNotContain(TOKEN, "wrong-fixture");
    }

    @Test
    void recordsReadAndMissWithoutRequestContents(CapturedOutput output) throws Exception {
        mvc.perform(get("/version").param("q", "query-marker").header("X-Forwarded-For", "203.0.113.221"))
                .andExpect(status().isOk());
        mvc.perform(get("/private-path-marker")).andExpect(status().isNotFound());
        assertThat(audit(output)).contains("method=GET route=/version peer=127.0.0.1 actor=anonymous status=200",
                "route=unmatched peer=127.0.0.1 actor=anonymous status=404")
                .doesNotContain("query-marker", "203.0.113.221", "private-path-marker");
    }

    @Test
    void recordsEscapedServerFailure(CapturedOutput output) {
        config.setAdminToken(TOKEN);
        doThrow(new IllegalStateException("private-error-marker")).when(builder).addDevMonthlyDataTaskToStack();
        assertThatThrownBy(() -> mvc.perform(post("/manually").header("X-Admin-Token", TOKEN)))
                .hasRootCauseInstanceOf(IllegalStateException.class);
        assertThat(audit(output)).contains("actor=operator status=500").doesNotContain(TOKEN, "private-error-marker");
    }
}
