package com.pingcap.ossinsightcoss.interval;

import com.pingcap.ossinsightcoss.dao.COSSInvestBean;
import com.pingcap.ossinsightcoss.dao.COSSInvestRepository;
import com.pingcap.ossinsightcoss.util.ConvertUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class FundingAuditTest {
    private final DevBuilder builder = new DevBuilder();

    void setup(int rows) throws Exception {
        List<COSSInvestBean> csv = IntStream.rangeClosed(1, rows).mapToObj(i -> {
            COSSInvestBean row = new COSSInvestBean();
            row.setId(i);
            row.setHasGithub(false);
            row.setCompany("unlogged-company-marker");
            return row;
        }).toList();
        builder.convertUtil = mock(ConvertUtil.class);
        builder.cossInvestRepository = mock(COSSInvestRepository.class);
        when(builder.convertUtil.readCOSSInvestBean()).thenReturn(csv);
        when(builder.cossInvestRepository.findAll()).thenReturn(List.of(csv.get(0)));
    }

    @Test
    void logsOnlyNewIdsInBoundedEvents(CapturedOutput output) throws Exception {
        setup(102);
        builder.buildDevDailyOfRepo();
        var events = output.getAll().lines().filter(l -> l.contains("event=funding_insert")).toList();
        assertThat(events).hasSize(2);
        assertThat(events.get(0)).contains("outcome=committed ids=[2, 3,").endsWith(", 101]");
        assertThat(events.get(1)).endsWith("ids=[102]");
        assertThat(output.getAll()).doesNotContain("unlogged-company-marker");
    }

    @Test
    void reportsFailedWriteWithoutClaimingSuccess(CapturedOutput output) throws Exception {
        setup(2);
        when(builder.cossInvestRepository.saveAll(any())).thenThrow(new DataIntegrityViolationException("fixture"));
        assertThatThrownBy(builder::buildDevDailyOfRepo).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(output.getAll()).contains("event=funding_import outcome=failed attempted=1")
                .doesNotContain("event=funding_insert outcome=committed");
    }
}
