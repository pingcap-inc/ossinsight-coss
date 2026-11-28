package com.pingcap.ossinsightcoss;

import com.pingcap.ossinsightcoss.dao.COSSInvestBean;
import com.pingcap.ossinsightcoss.dao.COSSInvestRepository;
import com.pingcap.ossinsightcoss.github.GitHubRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "coss.table-path=invalid-funding-fixture.csv")
@AutoConfigureMockMvc
class FundingImportContextTest {
    @Autowired MockMvc mvc;
    @MockitoBean GitHubRepository github;
    @Autowired COSSInvestRepository investments;

    @Test
    @Transactional
    void invalidReleaseLeavesTheDatabaseAndUnrelatedEndpointsAvailable() throws Exception {
        assertThat(investments.findAll()).extracting(COSSInvestBean::getId).doesNotContain(2, 3);
        COSSInvestBean previous = new COSSInvestBean();
        previous.setId(1);
        previous.setCompany("Previously published");
        investments.saveAndFlush(previous);
        mvc.perform(get("/config/coss-invest")).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(""));
        mvc.perform(get("/coss/all")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].company").value("Previously published"));
    }
}
